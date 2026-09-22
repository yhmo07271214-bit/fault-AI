package com.faultai.service.ai;

import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.dto.semantic.SemanticContext;
import com.faultai.dto.semantic.SemanticIssue;
import com.faultai.dto.semantic.SemanticIssueSummary;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import com.faultai.service.debug.DebugTrace;
import com.faultai.service.debug.DebugTraceContext;

@Component
public class SemanticDraftValidator {
    private static final Set<String> DECISION_TYPES = Set.of("yesNo", "choice", "none");
    private static final Set<String> TARGET_TYPES = Set.of("step", "end", "unresolved");

    public ValidationResult validate(FaultSemanticDraft draft, ParsedDocumentResponse document) {
        List<String> errors = new ArrayList<>();
        List<SemanticIssue> topologyIssues = new ArrayList<>();
        DebugTrace trace = DebugTraceContext.current();
        if (trace != null) trace.stage(8, "SEMANTIC_VALIDATOR");
        if (draft == null || draft.steps() == null || draft.steps().isEmpty()) {
            return new ValidationResult(List.of("SEMANTIC_STEPS_EMPTY: AI 返回的 Fault Semantic Draft 不包含任何 Logical Step，无法继续构建故障流程。"), List.of(), List.of());
        }

        Set<String> cellIds = sourceCellIds(document);
        Set<String> stepIds = new HashSet<>();
        for (LogicalStep step : draft.steps()) {
            if (step == null || !StringUtils.hasText(step.id()) || !stepIds.add(step.id())) {
                errors.add("每个 step 必须有唯一 id。");
                continue;
            }
            validateStepShape(step, cellIds, errors);
            if (trace != null && step != null) {
                trace.line("STEP stableStepId=" + step.id() + " decision.type=" + (step.decision() == null ? null : step.decision().type())
                        + " branchCount=" + (step.branches() == null ? null : step.branches().size()));
                if (step.branches() != null) for (int index = 0; index < step.branches().size(); index++) {
                    SemanticBranch branch = step.branches().get(index);
                    if (branch != null) trace.line("BRANCH sourceStepId=" + step.id() + " branchIndex=" + index + " condition=" + branch.condition()
                            + " transitionAction=" + (branch.transitionAction() == null ? null : branch.transitionAction().text())
                            + " answerRole=" + branch.answerRole()
                            + " target.type=" + (branch.target() == null ? null : branch.target().type())
                            + " target.stepId=" + (branch.target() == null ? null : branch.target().stepId())
                            + " target.text=" + (branch.target() == null ? null : branch.target().text())
                            + " confidence=" + branch.confidence() + " evidence=" + branch.evidence() + " AI_issues=" + branch.issues());
                }
            }
        }

        validateTargetsAndTopology(draft.steps(), stepIds, cellIds, errors, topologyIssues);
        collectIssues(draft.issues(), errors, topologyIssues);
        for (LogicalStep step : draft.steps()) {
            if (step == null) continue;
            collectIssues(step.issues(), errors, topologyIssues);
            if (step.branches() != null) for (SemanticBranch branch : step.branches()) if (branch != null) collectIssues(branch.issues(), errors, topologyIssues);
        }
        List<SemanticIssueSummary> summaries = summarizeIssues(draft, topologyIssues);
        if (trace != null) for (SemanticIssueSummary summary : summaries) {
            String origin = summary.stepId() == null && summary.branchIndex() == null ? "VALIDATOR_OR_DOCUMENT" : "AI_OR_LOCATED";
            trace.line("VALIDATOR_ISSUE code=" + summary.code() + " severity=" + summary.severity() + " sourceStepId=" + summary.stepId()
                    + " branchIndex=" + summary.branchIndex() + " origin=" + origin + " message=" + summary.message());
            if ("TARGET_STEP_UNRESOLVED".equals(summary.code())) traceTargetUnresolved(trace, summary, draft);
            if ("BRANCH_CONDITION_AMBIGUOUS".equals(summary.code())) traceBranchConditionAmbiguous(trace, summary, draft);
        }
        return new ValidationResult(List.copyOf(errors), List.copyOf(topologyIssues), summaries);
    }

    private void validateStepShape(LogicalStep step, Set<String> cellIds, List<String> errors) {
        if (step.subject() != null) {
            if (!StringUtils.hasText(step.subject().text())) errors.add("Step " + step.id() + " 的 subject.text 不能为空。");
            validateEvidence(step.subject().evidence(), cellIds, "Step " + step.id() + " subject", errors);
        }
        if (step.action() == null || !StringUtils.hasText(step.action().text())) {
            errors.add("Step " + step.id() + " 必须有唯一且非空的 action。");
        } else {
            validateEvidence(step.action().evidence(), cellIds, "Step " + step.id() + " action", errors);
        }
        if (step.decision() == null || !DECISION_TYPES.contains(step.decision().type())) {
            errors.add("Step " + step.id() + " 的 decision.type 无效。");
        } else {
            validateEvidence(step.decision().evidence(), cellIds, "Step " + step.id() + " decision", errors);
        }
        if (step.branches() == null || step.context() == null || step.issues() == null) {
            errors.add("Step " + step.id() + " 的 branches、context、issues 必须是数组。");
            return;
        }
        for (SemanticContext context : step.context()) {
            if (context == null || !StringUtils.hasText(context.role()) || !StringUtils.hasText(context.text())) {
                errors.add("Step " + step.id() + " 的 context 必须包含 role 和 text。");
            } else {
                validateEvidence(context.evidence(), cellIds, "Step " + step.id() + " context", errors);
            }
        }
    }

    private void validateTargetsAndTopology(
            List<LogicalStep> steps,
            Set<String> stepIds,
            Set<String> cellIds,
            List<String> errors,
            List<SemanticIssue> topologyIssues
    ) {
        Map<String, Set<String>> outgoing = new HashMap<>();
        Map<String, Integer> incoming = new HashMap<>();
        Map<String, Integer> endTargets = new HashMap<>();
        Map<String, LogicalStep> stepsById = new HashMap<>();
        for (String stepId : stepIds) {
            outgoing.put(stepId, new HashSet<>());
            incoming.put(stepId, 0);
            endTargets.put(stepId, 0);
        }
        for (LogicalStep step : steps) {
            if (step != null && stepIds.contains(step.id())) stepsById.putIfAbsent(step.id(), step);
        }

        for (LogicalStep step : steps) {
            if (step == null || step.branches() == null) continue;
            int branchIndex = 0;
            for (SemanticBranch branch : step.branches()) {
                if (branch == null) {
                    errors.add("Step " + step.id() + " 的 branch 必须是对象。");
                    branchIndex++;
                    continue;
                }
                validateAnswerRole(step, branch, branchIndex, errors, topologyIssues);
                if (!StringUtils.hasText(branch.condition())) topologyIssues.add(issue("BRANCH_CONDITION_MISSING", "Step " + step.id() + " 的 Branch condition 缺失，需人工确认。"));
                validateEvidence(branch.evidence(), cellIds, "Step " + step.id() + " branch", errors);
                if (branch.transitionAction() != null) {
                    if (!StringUtils.hasText(branch.transitionAction().text())) {
                        errors.add("Step " + step.id() + " 的 transitionAction.text 不能为空。");
                    }
                    validateEvidence(branch.transitionAction().evidence(), cellIds, "Step " + step.id() + " transitionAction", errors);
                }
                BranchTarget target = branch.target();
                if (target == null || !TARGET_TYPES.contains(target.type())) {
                    errors.add("Step " + step.id() + " 的 branch target 必须为 step 或 end。");
                    continue;
                }
                if ("step".equals(target.type())) {
                    if (!StringUtils.hasText(target.stepId()) || StringUtils.hasText(target.text())) {
                        errors.add("Step " + step.id() + " 的 step target 必须包含 stepId，且不能携带 end text。");
                    } else if (!stepIds.contains(target.stepId())) {
                        addUnresolvedTargetIssueIfMissing(step, branch, topologyIssues,
                                "Step " + step.id() + " 的 target Step 不存在，需要人工确认。");
                        traceTargetClassification(step.id(), branchIndex, "step", 0, "INSUFFICIENT_SOURCE_TARGET");
                    } else {
                        outgoing.get(step.id()).add(target.stepId());
                        incoming.compute(target.stepId(), (ignored, count) -> count + 1);
                        traceTargetClassification(step.id(), branchIndex, "step", 1, "MATCHED_IN_TABLE_STEP");
                        if (isExactTargetStepReference(branch, stepsById.get(target.stepId()))) {
                            topologyIssues.add(issue("TRANSITION_ACTION_TARGET_REFERENCE", "Step " + step.id() + " 的 transitionAction 与目标 Step 的现有 subject/action 完全相同，请复核是否仅为目标引用。"));
                        }
                    }
                } else if ("end".equals(target.type())) {
                    if (StringUtils.hasText(target.stepId()) || !StringUtils.hasText(target.text())) {
                        errors.add("Step " + step.id() + " 的 end target 必须有非空 text，且不能引用 stepId。");
                    } else if (branch.transitionAction() != null
                            && StringUtils.hasText(target.text())
                            && target.text().trim().equals(branch.transitionAction().text().trim())) {
                        errors.add("Step " + step.id() + " 的 end target 不得与 transitionAction 重复表达同一内容。");
                    } else {
                        endTargets.compute(step.id(), (ignored, count) -> count + 1);
                        traceTargetClassification(step.id(), branchIndex, "end", 0, "NO_IN_TABLE_STEP_TREAT_AS_END");
                    }
                } else if (target.candidateStepIds() == null) {
                    errors.add("Step " + step.id() + " 的 unresolved target 必须包含 candidateStepIds 数组。");
                } else {
                    addUnresolvedTargetIssueIfMissing(step, branch, topologyIssues,
                            "Step " + step.id() + " 的 Branch target 待人工确认。");
                    traceTargetClassification(step.id(), branchIndex, "unresolved", target.candidateStepIds().size(),
                            target.candidateStepIds().size() > 1 ? "AMBIGUOUS_IN_TABLE_TARGET" : "INSUFFICIENT_SOURCE_TARGET");
                }
                branchIndex++;
            }
        }
        if (!errors.isEmpty()) return;

        Set<String> entries = new HashSet<>();
        for (String stepId : stepIds) {
            if (incoming.get(stepId) == 0) entries.add(stepId);
            if (incoming.get(stepId) == 0 && outgoing.get(stepId).isEmpty() && endTargets.get(stepId) == 0) {
                topologyIssues.add(issue("TOPOLOGY_ISOLATED_STEP", "发现孤立 Logical Step：" + stepId + "。"));
            }
        }
        boolean cycle = hasCycle(stepIds, outgoing);
        if (entries.isEmpty() && cycle) {
            topologyIssues.add(issue("TOPOLOGY_CYCLE", "拓扑存在环路；入口按源流程首个 Logical Step 确定。"));
        } else if (entries.isEmpty()) {
            topologyIssues.add(issue("TOPOLOGY_MULTIPLE_ENTRIES", "未找到可确定的拓扑入口；入口按源流程首个 Logical Step 确定。"));
        } else {
            if (entries.size() > 1) topologyIssues.add(issue("TOPOLOGY_MULTIPLE_ENTRIES", "检测到多个入口或不连通组件：" + String.join("、", entries) + "。"));
            for (String entry : entries) {
                if (!canReachEnd(entry, outgoing, endTargets, new HashSet<>())) topologyIssues.add(issue("TOPOLOGY_NO_REACHABLE_END", "从入口 " + entry + " 出发未发现可到达的 End。"));
            }
        }
        if (cycle && !entries.isEmpty()) topologyIssues.add(issue("TOPOLOGY_CYCLE", "检测到 Step 环路；入口按源流程首个 Logical Step 确定。"));
    }

    private void addUnresolvedTargetIssueIfMissing(LogicalStep step, SemanticBranch branch, List<SemanticIssue> topologyIssues, String message) {
        boolean declared = branch.issues() != null && branch.issues().stream()
                .filter(item -> item != null).map(SemanticIssue::code).anyMatch("TARGET_STEP_UNRESOLVED"::equals);
        if (!declared) topologyIssues.add(new SemanticIssue("TARGET_STEP_UNRESOLVED", "blocking", message));
    }

    private void traceTargetClassification(String stepId, int branchIndex, String targetType, int candidateCount, String reason) {
        DebugTrace trace = DebugTraceContext.current();
        if (trace != null) trace.line("TARGET_CLASSIFICATION sourceStepId=" + stepId + " branchIndex=" + branchIndex
                + " targetType=" + targetType + " inTableCandidateCount=" + candidateCount + " reason=" + reason);
    }

    private void validateAnswerRole(LogicalStep step, SemanticBranch branch, int branchIndex, List<String> errors, List<SemanticIssue> topologyIssues) {
        String decisionType = step.decision() == null ? null : step.decision().type();
        if (!"yesNo".equals(decisionType)) {
            if (branch.answerRole() != null) errors.add("Step " + step.id() + " 的 " + decisionType + " branch answerRole 必须为 null。");
            return;
        }
        if (branch.answerRole() != null && !isAnswerRole(branch.answerRole())) {
            errors.add("Step " + step.id() + " 的 yesNo branch answerRole 只能为 yes、no 或 null。");
        }
        if (!isAnswerRole(branch.answerRole())) {
            topologyIssues.add(new SemanticIssue("YES_NO_ROLE_AMBIGUOUS", "blocking",
                    "Step " + step.id() + " 的 Branch " + branchIndex + " 未能可靠确定 yes/no 角色，需要人工确认。"));
        }
        long yesCount = step.branches().stream().filter(item -> item != null && "yes".equals(item.answerRole())).count();
        long noCount = step.branches().stream().filter(item -> item != null && "no".equals(item.answerRole())).count();
        if (step.branches().size() != 2 || yesCount != 1 || noCount != 1) {
            String message = "Step " + step.id() + " 的 yesNo 分支必须恰有两个且分别为一个 yes、一个 no，需要人工确认。";
            if (topologyIssues.stream().noneMatch(issue -> "YES_NO_ROLE_AMBIGUOUS".equals(issue.code()) && message.equals(issue.message()))) {
                topologyIssues.add(new SemanticIssue("YES_NO_ROLE_AMBIGUOUS", "blocking", message));
            }
        }
    }

    private boolean isAnswerRole(String answerRole) {
        return "yes".equals(answerRole) || "no".equals(answerRole);
    }

    private boolean canReachEnd(String stepId, Map<String, Set<String>> outgoing, Map<String, Integer> endTargets, Set<String> visiting) {
        if (endTargets.get(stepId) > 0) return true;
        if (!visiting.add(stepId)) return false;
        for (String next : outgoing.get(stepId)) {
            if (canReachEnd(next, outgoing, endTargets, new HashSet<>(visiting))) return true;
        }
        return false;
    }

    private boolean hasCycle(Set<String> stepIds, Map<String, Set<String>> outgoing) {
        Set<String> visited = new HashSet<>();
        Set<String> visiting = new HashSet<>();
        for (String stepId : stepIds) {
            if (hasCycle(stepId, outgoing, visited, visiting)) return true;
        }
        return false;
    }

    private boolean hasCycle(String stepId, Map<String, Set<String>> outgoing, Set<String> visited, Set<String> visiting) {
        if (visiting.contains(stepId)) return true;
        if (!visited.add(stepId)) return false;
        visiting.add(stepId);
        for (String next : outgoing.get(stepId)) {
            if (hasCycle(next, outgoing, visited, visiting)) return true;
        }
        visiting.remove(stepId);
        return false;
    }

    private Set<String> sourceCellIds(ParsedDocumentResponse document) {
        Set<String> result = new HashSet<>();
        for (DocumentBlock block : document.blocks()) {
            if (block instanceof TableBlock table) {
                for (var row : table.rows()) for (TableCell cell : row.cells()) result.add(cell.cellId());
            }
        }
        return result;
    }

    private void validateEvidence(List<Evidence> evidence, Set<String> cellIds, String owner, List<String> errors) {
        if (evidence == null) {
            errors.add(owner + " 的 evidence 必须是数组。");
            return;
        }
        for (Evidence item : evidence) {
            if (item == null || !StringUtils.hasText(item.cellId()) || !StringUtils.hasText(item.sourceText()) || !cellIds.contains(item.cellId())) {
                errors.add(owner + " 引用了不存在或不完整的 cell evidence。");
            }
        }
    }

    private boolean isExactTargetStepReference(SemanticBranch branch, LogicalStep targetStep) {
        if (branch.transitionAction() == null || targetStep == null) return false;
        String transitionText = normalizedText(branch.transitionAction().text());
        return transitionText.equals(normalizedText(targetStep.action() == null ? null : targetStep.action().text()))
                || transitionText.equals(normalizedText(targetStep.subject() == null ? null : targetStep.subject().text()));
    }

    private String normalizedText(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ");
    }

    private void collectIssues(List<SemanticIssue> declared, List<String> errors, List<SemanticIssue> issues) {
        if (declared == null) { errors.add("issues 必须是数组。"); return; }
        for (SemanticIssue item : declared) issues.add(SemanticIssuePolicy.effective(item));
    }

    private SemanticIssue issue(String code, String message) { return new SemanticIssue(code, "warning", message); }

    private List<SemanticIssueSummary> summarizeIssues(FaultSemanticDraft draft, List<SemanticIssue> generatedAndDeclared) {
        List<SemanticIssueSummary> result = new ArrayList<>();
        if (draft.issues() != null) for (SemanticIssue issue : draft.issues()) result.add(summary(issue, null, null, List.of()));
        for (LogicalStep step : draft.steps()) {
            if (step == null) continue;
            if (step.issues() != null) for (SemanticIssue issue : step.issues()) result.add(summary(issue, step.id(), null, stepEvidence(step)));
            if (step.branches() != null) for (int index = 0; index < step.branches().size(); index++) {
                SemanticBranch branch = step.branches().get(index);
                if (branch != null && branch.issues() != null) for (SemanticIssue issue : branch.issues()) {
                    result.add(summary(issue, step.id(), index, branchEvidence(branch)));
                }
            }
        }
        for (SemanticIssue issue : generatedAndDeclared) {
            SemanticIssue effective = SemanticIssuePolicy.effective(issue);
            boolean exists = result.stream().anyMatch(item -> item.code().equals(effective.code()) && item.message().equals(effective.message()));
            if (!exists && addLocatedGeneratedIssue(result, draft, effective)) continue;
            if (!exists) result.add(new SemanticIssueSummary(effective.code(), effective.severity(), effective.message(), null, null, List.of()));
        }
        return deduplicateSummaries(result);
    }

    private List<SemanticIssueSummary> deduplicateSummaries(List<SemanticIssueSummary> summaries) {
        Map<String, SemanticIssueSummary> result = new LinkedHashMap<>();
        for (SemanticIssueSummary item : summaries) {
            String key = item.code() + "\u0000" + item.stepId() + "\u0000" + item.branchIndex();
            result.putIfAbsent(key, item);
        }
        return List.copyOf(result.values());
    }

    private boolean addLocatedGeneratedIssue(List<SemanticIssueSummary> result, FaultSemanticDraft draft, SemanticIssue issue) {
        boolean located = false;
        for (LogicalStep step : draft.steps()) {
            if (step == null || step.branches() == null) continue;
            for (int index = 0; index < step.branches().size(); index++) {
                SemanticBranch branch = step.branches().get(index);
                if (branch == null) continue;
                boolean missingCondition = "BRANCH_CONDITION_MISSING".equals(issue.code()) && !StringUtils.hasText(branch.condition());
                boolean unresolvedTarget = "TARGET_STEP_UNRESOLVED".equals(issue.code()) && branch.target() != null
                        && ("unresolved".equals(branch.target().type()) || ("step".equals(branch.target().type())
                        && (!StringUtils.hasText(branch.target().stepId()) || !draft.steps().stream().filter(item -> item != null)
                        .map(LogicalStep::id).anyMatch(id -> branch.target().stepId().equals(id)))));
                if (missingCondition || unresolvedTarget) {
                    result.add(summary(issue, step.id(), index, branchEvidence(branch)));
                    located = true;
                }
            }
        }
        return located;
    }

    private SemanticIssueSummary summary(SemanticIssue issue, String stepId, Integer branchIndex, List<Evidence> sourceRefs) {
        SemanticIssue effective = SemanticIssuePolicy.effective(issue);
        return new SemanticIssueSummary(effective.code(), effective.severity(), effective.message(), stepId, branchIndex, sourceRefs);
    }

    private void traceTargetUnresolved(DebugTrace trace, SemanticIssueSummary summary, FaultSemanticDraft draft) {
        trace.line("TARGET_STEP_UNRESOLVED_TRIGGER_REASON=Structured issue was present in Semantic Draft; no validator rule inferred a target from sourceText.");
        trace.line("TARGET_STEP_UNRESOLVED sourceStepId=" + summary.stepId() + " branchIndex=" + summary.branchIndex()
                + " candidateSteps=" + draft.steps().stream().map(LogicalStep::id).toList() + " sourceRefs=" + summary.sourceRefs());
    }

    private void traceBranchConditionAmbiguous(DebugTrace trace, SemanticIssueSummary summary, FaultSemanticDraft draft) {
        SemanticBranch branch = null;
        if (summary.stepId() != null && summary.branchIndex() != null) {
            branch = draft.steps().stream().filter(step -> summary.stepId().equals(step.id())).findFirst()
                    .filter(step -> summary.branchIndex() < step.branches().size()).map(step -> step.branches().get(summary.branchIndex())).orElse(null);
        }
        trace.line("BRANCH_CONDITION_AMBIGUOUS sourceStepId=" + summary.stepId() + " branchIndex=" + summary.branchIndex()
                + " condition=" + (branch == null ? null : branch.condition()) + " transitionAction=" + (branch == null || branch.transitionAction() == null ? null : branch.transitionAction().text())
                + " target=" + (branch == null ? null : branch.target()) + " evidence=" + summary.sourceRefs()
                + " origin=AI_OR_LOCATED; validator preserved structured blocking code without inferring a condition.");
    }

    private List<Evidence> stepEvidence(LogicalStep step) {
        List<Evidence> result = new ArrayList<>();
        if (step.subject() != null && step.subject().evidence() != null) result.addAll(step.subject().evidence());
        if (step.action() != null && step.action().evidence() != null) result.addAll(step.action().evidence());
        if (step.decision() != null && step.decision().evidence() != null) result.addAll(step.decision().evidence());
        return List.copyOf(result);
    }

    private List<Evidence> branchEvidence(SemanticBranch branch) {
        List<Evidence> result = new ArrayList<>();
        if (branch.evidence() != null) result.addAll(branch.evidence());
        if (branch.transitionAction() != null && branch.transitionAction().evidence() != null) result.addAll(branch.transitionAction().evidence());
        return List.copyOf(result);
    }

    public record ValidationResult(List<String> errors, List<SemanticIssue> topologyIssues, List<SemanticIssueSummary> issueSummaries) {
        public boolean hasErrors() {
            return !errors.isEmpty();
        }

        public boolean hasBlockingIssues() { return topologyIssues.stream().anyMatch(SemanticIssuePolicy::isBlocking); }
    }
}
