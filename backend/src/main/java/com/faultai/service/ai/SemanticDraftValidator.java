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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class SemanticDraftValidator {
    private static final Set<String> DECISION_TYPES = Set.of("yesNo", "choice", "none");
    private static final Set<String> TARGET_TYPES = Set.of("step", "end");

    public ValidationResult validate(FaultSemanticDraft draft, ParsedDocumentResponse document) {
        List<String> errors = new ArrayList<>();
        List<String> topologyIssues = new ArrayList<>();
        if (draft == null || draft.steps() == null) {
            return new ValidationResult(List.of("steps 必须是数组。"), List.of());
        }

        Set<String> cellIds = sourceCellIds(document);
        Set<String> stepIds = new HashSet<>();
        for (LogicalStep step : draft.steps()) {
            if (step == null || !StringUtils.hasText(step.id()) || !stepIds.add(step.id())) {
                errors.add("每个 step 必须有唯一 id。");
                continue;
            }
            validateStepShape(step, cellIds, errors);
        }

        validateTargetsAndTopology(draft.steps(), stepIds, cellIds, errors, topologyIssues);
        return new ValidationResult(List.copyOf(errors), List.copyOf(topologyIssues));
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
            List<String> topologyIssues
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
            for (SemanticBranch branch : step.branches()) {
                if (branch == null || !StringUtils.hasText(branch.condition())) {
                    errors.add("Step " + step.id() + " 的 branch 必须包含 condition。");
                    continue;
                }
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
                    if (!StringUtils.hasText(target.stepId()) || !stepIds.contains(target.stepId()) || StringUtils.hasText(target.text())) {
                        errors.add("Step " + step.id() + " 的 step target 必须引用现有 stepId，且不能携带 end text。");
                    } else {
                        outgoing.get(step.id()).add(target.stepId());
                        incoming.compute(target.stepId(), (ignored, count) -> count + 1);
                        if (isExactTargetStepReference(branch, stepsById.get(target.stepId()))) {
                            topologyIssues.add("Step " + step.id() + " 的 transitionAction 与目标 Step 的现有 subject/action 完全相同，请复核是否仅为目标引用。");
                        }
                    }
                } else {
                    if (StringUtils.hasText(target.stepId()) || !StringUtils.hasText(target.text())) {
                        errors.add("Step " + step.id() + " 的 end target 必须有非空 text，且不能引用 stepId。");
                    } else if (branch.transitionAction() != null
                            && StringUtils.hasText(target.text())
                            && target.text().trim().equals(branch.transitionAction().text().trim())) {
                        errors.add("Step " + step.id() + " 的 end target 不得与 transitionAction 重复表达同一内容。");
                    } else {
                        endTargets.compute(step.id(), (ignored, count) -> count + 1);
                    }
                }
            }
        }
        if (!errors.isEmpty()) return;

        Set<String> entries = new HashSet<>();
        for (String stepId : stepIds) {
            if (incoming.get(stepId) == 0) entries.add(stepId);
            if (incoming.get(stepId) == 0 && outgoing.get(stepId).isEmpty() && endTargets.get(stepId) == 0) {
                topologyIssues.add("发现孤立 Logical Step：" + stepId + "。");
            }
        }
        if (entries.isEmpty()) {
            topologyIssues.add("未找到拓扑入口 Step；图中可能存在环路。");
        } else {
            if (entries.size() > 1) topologyIssues.add("检测到多个入口或不连通组件：" + String.join("、", entries) + "。");
            for (String entry : entries) {
                if (!canReachEnd(entry, outgoing, endTargets, new HashSet<>())) {
                    topologyIssues.add("从入口 " + entry + " 出发未发现可到达的 End。");
                }
            }
        }
        if (hasCycle(stepIds, outgoing)) topologyIssues.add("检测到 Step 环路；本批仅提示，不阻断识别。");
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

    public record ValidationResult(List<String> errors, List<String> topologyIssues) {
        public boolean hasErrors() {
            return !errors.isEmpty();
        }
    }
}
