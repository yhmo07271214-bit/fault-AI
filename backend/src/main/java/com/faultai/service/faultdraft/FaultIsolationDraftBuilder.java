package com.faultai.service.faultdraft;

import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.faultdraft.FaultActionDraft;
import com.faultai.dto.faultdraft.FaultAnswerDraft;
import com.faultai.dto.faultdraft.FaultAnswerLinkDraft;
import com.faultai.dto.faultdraft.FaultDraftReviewIssue;
import com.faultai.dto.faultdraft.FaultDraftSourceMapEntry;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.faultdraft.FaultQuestionDraft;
import com.faultai.dto.faultdraft.FaultUnmappedItem;
import com.faultai.dto.faultdraft.IsolationProcedureEndDraft;
import com.faultai.dto.faultdraft.IsolationStepDraft;
import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.dto.semantic.SemanticIssueSummary;
import com.faultai.service.ai.SemanticDraftValidator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Deterministically maps validated Semantic Draft content to an editable Fault-XSD-aligned draft.
 * It intentionally neither derives new steps nor normalizes transitionAction into XSD components.
 */
@Service
public class FaultIsolationDraftBuilder {
    private final SemanticDraftValidator semanticDraftValidator;

    public FaultIsolationDraftBuilder(SemanticDraftValidator semanticDraftValidator) {
        this.semanticDraftValidator = semanticDraftValidator;
    }

    public FaultIsolationDraft build(FaultSemanticDraft draft, ParsedDocumentResponse document) {
        SemanticDraftValidator.ValidationResult validation = semanticDraftValidator.validate(draft, document);
        if (validation.hasErrors()) {
            throw new FaultIsolationDraftBuildException("Semantic Draft 未通过结构校验，无法生成 Fault Isolation Draft。", validation.errors());
        }
        if (draft.steps().isEmpty()) {
            throw new FaultIsolationDraftBuildException("Semantic Draft 没有可转换的 Logical Step。", List.of("steps 不能为空。"));
        }
        return new BuildState(draft, validation.issueSummaries()).build();
    }

    private static final class BuildState {
        private final FaultSemanticDraft draft;
        private final Map<String, LogicalStep> stepsById = new LinkedHashMap<>();
        private final List<FaultDraftReviewIssue> reviewIssues = new ArrayList<>();
        private final List<FaultUnmappedItem> unmappedItems = new ArrayList<>();
        private final List<IsolationProcedureEndDraft> ends = new ArrayList<>();

        private BuildState(FaultSemanticDraft draft, List<SemanticIssueSummary> semanticIssues) {
            this.draft = draft;
            for (LogicalStep step : draft.steps()) stepsById.put(step.id(), step);
            for (SemanticIssueSummary issue : semanticIssues) {
                if ("blocking".equals(issue.severity())) {
                    reviewIssues.add(new FaultDraftReviewIssue(draftReviewCode(issue.code()), issue.message(), issue.stepId(), issue.branchIndex(),
                            distinctEvidence(safe(issue.sourceRefs())), null, candidatesFor(issue.stepId(), issue.branchIndex())));
                }
            }
        }

        private FaultIsolationDraft build() {
            List<IsolationStepDraft> steps = new ArrayList<>();
            for (LogicalStep semanticStep : draft.steps()) steps.add(buildStep(semanticStep));
            steps.sort(Comparator.comparing(IsolationStepDraft::id));
            ends.sort(Comparator.comparing(IsolationProcedureEndDraft::id));
            List<FaultDraftReviewIssue> stableIssues = distinctIssues(reviewIssues);
            List<FaultUnmappedItem> stableUnmapped = List.copyOf(unmappedItems);
            List<FaultDraftSourceMapEntry> sourceMap = sourceMap(steps, ends);
            String entryStepId = faultStepId(draft.steps().get(0).id());
            String status = stableIssues.isEmpty() ? "READY" : "REVIEW_REQUIRED";
            FaultIsolationDraft provisional = new FaultIsolationDraft(draft.documentSummary(), entryStepId, List.copyOf(steps), List.copyOf(ends),
                    stableUnmapped, stableIssues, sourceMap, status, null);
            return new FaultIsolationDraft(provisional.documentSummary(), provisional.entryStepId(), provisional.isolationSteps(), provisional.procedureEnds(),
                    provisional.unmappedItems(), provisional.reviewIssues(), provisional.sourceMap(), provisional.status(), FaultIsolationDraftFingerprint.create(provisional));
        }

        private IsolationStepDraft buildStep(LogicalStep step) {
            List<FaultDraftReviewIssue> stepIssues = new ArrayList<>(issuesFor(step.id(), null));
            List<FaultActionDraft> actions = List.of(new FaultActionDraft(actionText(step), actionEvidence(step)));
            FaultQuestionDraft question = question(step, stepIssues);
            FaultAnswerDraft answer = answer(step, stepIssues);
            if ("none".equals(step.decision().type())) {
                FaultDraftReviewIssue issue = review("ACTION_ONLY_STEP_REQUIRES_REVIEW",
                        "检测到纯动作 Step，当前 Fault 标准结构无法直接一一映射，请在标准流程图中人工调整。",
                        step.id(), null, allStepEvidence(step), actionText(step), List.of());
                addIssue(stepIssues, issue);
                unmappedItems.add(new FaultUnmappedItem("ACTION_ONLY_STEP", step.id(), actionText(step), allStepEvidence(step)));
            }
            List<FaultDraftReviewIssue> stableStepIssues = distinctIssues(reviewIssues.stream()
                    .filter(issue -> same(step.id(), issue.sourceSemanticStepId())).toList());
            return new IsolationStepDraft(faultStepId(step.id()), step.id(), actions, question, answer,
                    stableStepIssues.isEmpty() ? "READY" : "REVIEW_REQUIRED", stableStepIssues, allStepEvidence(step));
        }

        private FaultQuestionDraft question(LogicalStep step, List<FaultDraftReviewIssue> stepIssues) {
            if ("none".equals(step.decision().type())) return null;
            if (StringUtils.hasText(step.decision().question())) {
                return new FaultQuestionDraft(step.decision().question(), "EXPLICIT_QUESTION", safe(step.decision().evidence()));
            }
            if (StringUtils.hasText(step.decision().criterion())) {
                return new FaultQuestionDraft(step.decision().criterion(), "CRITERION", safe(step.decision().evidence()));
            }
            FaultDraftReviewIssue issue = review("QUESTION_MISSING", "未提供明确 Question 或 criterion，需要人工确认。",
                    step.id(), null, safe(step.decision().evidence()), null, List.of());
            addIssue(stepIssues, issue);
            return new FaultQuestionDraft(null, "MISSING", safe(step.decision().evidence()));
        }

        private FaultAnswerDraft answer(LogicalStep step, List<FaultDraftReviewIssue> stepIssues) {
            return switch (step.decision().type()) {
                case "yesNo" -> yesNoAnswer(step, stepIssues);
                case "choice" -> choiceAnswer(step, stepIssues);
                default -> null;
            };
        }

        private FaultAnswerDraft yesNoAnswer(LogicalStep step, List<FaultDraftReviewIssue> stepIssues) {
            List<SemanticBranch> branches = safe(step.branches());
            long yesCount = branches.stream().filter(branch -> "yes".equals(branch.answerRole())).count();
            long noCount = branches.stream().filter(branch -> "no".equals(branch.answerRole())).count();
            boolean validPair = branches.size() == 2 && yesCount == 1 && noCount == 1;
            if (!validPair) {
                FaultDraftReviewIssue issue = review("YES_NO_ROLE_AMBIGUOUS", "yesNo 分支必须恰有两个且分别为一个 yes、一个 no，需要人工确认。",
                        step.id(), null, allBranchEvidence(branches), null, List.of());
                addIssue(stepIssues, issue);
            }
            FaultAnswerLinkDraft yes = null;
            FaultAnswerLinkDraft no = null;
            for (int index = 0; index < branches.size(); index++) {
                SemanticBranch branch = branches.get(index);
                List<FaultDraftReviewIssue> linkIssues = new ArrayList<>(issuesFor(step.id(), index));
                if (!"yes".equals(branch.answerRole()) && !"no".equals(branch.answerRole())) {
                    addIssue(linkIssues, review("YES_NO_ROLE_AMBIGUOUS", "该分支未能可靠确定 yes/no 角色，需要人工确认。",
                            step.id(), index, branchEvidence(branch), branch.condition(), candidates(branch.target())));
                }
                FaultAnswerLinkDraft link = link(step, index, branch, linkIssues);
                if (validPair && "yes".equals(branch.answerRole())) yes = link;
                if (validPair && "no".equals(branch.answerRole())) no = link;
                if (!validPair) unmappedItems.add(new FaultUnmappedItem("YES_NO_BRANCH_ROLE_UNMAPPED", step.id(), branch.condition(), branchEvidence(branch)));
            }
            return new FaultAnswerDraft("YES_NO", yes, no, List.of());
        }

        private FaultAnswerDraft choiceAnswer(LogicalStep step, List<FaultDraftReviewIssue> stepIssues) {
            List<FaultAnswerLinkDraft> choices = new ArrayList<>();
            List<SemanticBranch> branches = safe(step.branches());
            for (int index = 0; index < branches.size(); index++) {
                SemanticBranch branch = branches.get(index);
                List<FaultDraftReviewIssue> linkIssues = new ArrayList<>(issuesFor(step.id(), index));
                if (!StringUtils.hasText(branch.condition())) {
                    addIssue(linkIssues, review("CHOICE_TEXT_MISSING", "Choice 文本缺失，需要人工确认。", step.id(), index,
                            branchEvidence(branch), null, candidates(branch.target())));
                }
                choices.add(link(step, index, branch, linkIssues));
            }
            return new FaultAnswerDraft("CHOICES", null, null, List.copyOf(choices));
        }

        private FaultAnswerLinkDraft link(LogicalStep owner, int branchIndex, SemanticBranch branch, List<FaultDraftReviewIssue> localIssues) {
            BranchTarget target = branch.target();
            String targetType = "UNRESOLVED";
            String targetRefId = null;
            List<String> candidates = candidates(target);
            if (branch.transitionAction() != null && StringUtils.hasText(branch.transitionAction().text())) {
                String additionalAction = branch.transitionAction().text();
                addIssue(localIssues, review("UNMAPPED_BRANCH_ADDITIONAL_ACTION",
                        "检测到该分支包含附加动作“" + additionalAction + "”，Fault 标准结构无法直接一一映射，请在标准流程图中人工调整。",
                        owner.id(), branchIndex, branchEvidence(branch), additionalAction, candidates));
                unmappedItems.add(new FaultUnmappedItem("BRANCH_ADDITIONAL_ACTION", owner.id(), additionalAction, branchEvidence(branch)));
            }
            if (target != null && "step".equals(target.type()) && stepsById.containsKey(target.stepId())) {
                targetType = "STEP";
                targetRefId = faultStepId(target.stepId());
                candidates = List.of();
            } else if (target != null && "end".equals(target.type())) {
                targetType = "END";
                targetRefId = endId(owner.id(), branchIndex);
                candidates = List.of();
                addEnd(owner, branchIndex, branch);
            } else {
                if (localIssues.stream().noneMatch(issue -> "TARGET_UNRESOLVED".equals(issue.code()))) {
                    addIssue(localIssues, review("TARGET_UNRESOLVED", "Branch target 待人工确认。", owner.id(), branchIndex,
                            branchEvidence(branch), branch.condition(), candidates));
                }
            }
            List<FaultDraftReviewIssue> stableLocalIssues = distinctIssues(localIssues);
            return new FaultAnswerLinkDraft(branch.condition(), targetRefId, targetType, candidates,
                    stableLocalIssues.isEmpty() ? "READY" : "REVIEW_REQUIRED", stableLocalIssues, branchEvidence(branch));
        }

        private void addEnd(LogicalStep owner, int branchIndex, SemanticBranch branch) {
            String id = endId(owner.id(), branchIndex);
            if (ends.stream().anyMatch(end -> id.equals(end.id()))) return;
            String text = branch.target().text();
            ends.add(new IsolationProcedureEndDraft(id, owner.id(), branchIndex, "结束",
                    List.of(new FaultActionDraft(text, branchEvidence(branch))), branchEvidence(branch)));
        }

        private List<FaultDraftSourceMapEntry> sourceMap(List<IsolationStepDraft> steps, List<IsolationProcedureEndDraft> stableEnds) {
            List<FaultDraftSourceMapEntry> entries = new ArrayList<>();
            for (IsolationStepDraft step : steps) entries.add(new FaultDraftSourceMapEntry(step.id(), step.sourceSemanticStepId(), null, step.sourceRefs()));
            for (IsolationProcedureEndDraft end : stableEnds) entries.add(new FaultDraftSourceMapEntry(end.id(), end.sourceSemanticStepId(), end.sourceBranchIndex(), end.sourceRefs()));
            entries.sort(Comparator.comparing(FaultDraftSourceMapEntry::faultDraftId));
            return List.copyOf(entries);
        }

        private List<FaultDraftReviewIssue> issuesFor(String stepId, Integer branchIndex) {
            return reviewIssues.stream().filter(item -> same(stepId, item.sourceSemanticStepId()) && same(branchIndex, item.branchIndex())).toList();
        }

        private void addIssue(List<FaultDraftReviewIssue> destination, FaultDraftReviewIssue issue) {
            destination.add(issue);
            reviewIssues.add(issue);
        }

        private FaultDraftReviewIssue review(String code, String message, String stepId, Integer branchIndex,
                                             List<Evidence> refs, String relatedText, List<String> candidates) {
            return new FaultDraftReviewIssue(code, message, stepId, branchIndex, safe(refs), relatedText, safe(candidates));
        }

        private List<String> candidatesFor(String stepId, Integer branchIndex) {
            if (stepId == null || branchIndex == null) return List.of();
            LogicalStep step = stepsById.get(stepId);
            if (step == null || branchIndex < 0 || branchIndex >= step.branches().size()) return List.of();
            return candidates(step.branches().get(branchIndex).target());
        }

        private static List<String> candidates(BranchTarget target) {
            if (target == null) return List.of();
            if ("step".equals(target.type()) && StringUtils.hasText(target.stepId())) return List.of(target.stepId());
            return safe(target.candidateStepIds());
        }
        private static String faultStepId(String semanticId) { return "FSTEP-" + semanticId; }
        private static String endId(String semanticId, int branchIndex) { return "FEND-" + semanticId + "-B" + branchIndex; }
        private static String actionText(LogicalStep step) {
            String subject = step.subject() == null ? null : step.subject().text();
            String action = step.action() == null ? null : step.action().text();
            return StringUtils.hasText(subject) && StringUtils.hasText(action) && !action.contains(subject) ? subject + "：" + action : action;
        }
        private static List<Evidence> actionEvidence(LogicalStep step) {
            List<Evidence> result = new ArrayList<>();
            if (step.subject() != null) result.addAll(safe(step.subject().evidence()));
            if (step.action() != null) result.addAll(safe(step.action().evidence()));
            return distinctEvidence(result);
        }
        private static List<Evidence> allStepEvidence(LogicalStep step) {
            List<Evidence> result = new ArrayList<>(actionEvidence(step));
            if (step.decision() != null) result.addAll(safe(step.decision().evidence()));
            return distinctEvidence(result);
        }
        private static List<Evidence> branchEvidence(SemanticBranch branch) {
            List<Evidence> result = new ArrayList<>(safe(branch.evidence()));
            if (branch.transitionAction() != null) result.addAll(safe(branch.transitionAction().evidence()));
            return distinctEvidence(result);
        }
        private static List<Evidence> allBranchEvidence(List<SemanticBranch> branches) {
            List<Evidence> result = new ArrayList<>();
            for (SemanticBranch branch : branches) result.addAll(branchEvidence(branch));
            return distinctEvidence(result);
        }
        private static List<Evidence> distinctEvidence(List<Evidence> refs) {
            Map<String, Evidence> result = new LinkedHashMap<>();
            for (Evidence ref : refs) if (ref != null) result.putIfAbsent(ref.cellId() + "\u0000" + ref.sourceText(), ref);
            return List.copyOf(result.values());
        }
        private static List<FaultDraftReviewIssue> distinctIssues(List<FaultDraftReviewIssue> issues) {
            Map<String, FaultDraftReviewIssue> result = new LinkedHashMap<>();
            for (FaultDraftReviewIssue issue : issues) result.putIfAbsent(issue.code() + "\u0000" + issue.sourceSemanticStepId() + "\u0000" + issue.branchIndex(), issue);
            return List.copyOf(result.values());
        }
        private static String draftReviewCode(String semanticCode) {
            return "TARGET_STEP_UNRESOLVED".equals(semanticCode) ? "TARGET_UNRESOLVED" : semanticCode;
        }
        private static boolean same(Object left, Object right) { return left == null ? right == null : left.equals(right); }
        private static <T> List<T> safe(List<T> values) { return values == null ? List.of() : List.copyOf(values); }
    }
}
