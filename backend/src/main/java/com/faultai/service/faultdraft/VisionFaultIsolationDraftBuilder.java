package com.faultai.service.faultdraft;

import com.faultai.dto.faultdraft.*;
import com.faultai.dto.semantic.DocumentSummary;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.vision.*;
import com.faultai.service.ai.VisionSemanticDraftValidator;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Deterministic Vision Semantic -> Fault draft projection. It neither invokes AI nor reinterprets the image. */
@Service
public class VisionFaultIsolationDraftBuilder {
    private final VisionSemanticDraftValidator validator;
    public VisionFaultIsolationDraftBuilder(VisionSemanticDraftValidator validator) { this.validator = validator; }

    public FaultIsolationDraft build(VisionFaultSemanticDraft draft) {
        List<String> errors = validator.validate(draft);
        if (!errors.isEmpty() || "FAILED".equals(draft.status())) throw new FaultIsolationDraftBuildException("Vision Semantic 未通过结构校验，无法生成 Fault Isolation Draft。", errors.isEmpty() ? List.of("Vision Semantic 为 FAILED。") : errors);
        return new State(draft).build();
    }

    private static final class State {
        private final VisionFaultSemanticDraft draft;
        private final Map<String, VisionSemanticStep> steps = new LinkedHashMap<>();
        private final Map<String, VisionProcedureEnd> ends = new LinkedHashMap<>();
        private final Map<String, VisionSourceRegion> regions = new HashMap<>();
        private final List<FaultDraftReviewIssue> issues = new ArrayList<>();
        private final List<FaultUnmappedItem> unmapped = new ArrayList<>();
        State(VisionFaultSemanticDraft draft) {
            this.draft = draft;
            for (VisionSemanticStep item : safe(draft.steps())) steps.put(item.id(), item);
            for (VisionProcedureEnd item : safe(draft.procedureEnds())) ends.put(item.id(), item);
            for (VisionSourceRegion item : safe(draft.sourceRegions())) regions.put(item.id(), item);
        }
        FaultIsolationDraft build() {
            for (VisionReviewIssue issue : safe(draft.reviewIssues())) issues.add(review(issue.code(), issue.message(), null, null, evidence(issue.sourceRegions()), null, List.of()));
            List<IsolationStepDraft> mappedSteps = new ArrayList<>();
            for (VisionSemanticStep step : steps.values()) mappedSteps.add(step(step));
            List<IsolationProcedureEndDraft> mappedEnds = new ArrayList<>();
            for (VisionProcedureEnd end : ends.values()) mappedEnds.add(end(end));
            mappedSteps.sort(Comparator.comparing(IsolationStepDraft::id)); mappedEnds.sort(Comparator.comparing(IsolationProcedureEndDraft::id));
            List<FaultDraftSourceMapEntry> sourceMap = new ArrayList<>();
            for (IsolationStepDraft step : mappedSteps) sourceMap.add(new FaultDraftSourceMapEntry(step.id(), step.sourceSemanticStepId(), null, step.sourceRefs()));
            for (IsolationProcedureEndDraft end : mappedEnds) sourceMap.add(new FaultDraftSourceMapEntry(end.id(), null, null, end.sourceRefs()));
            sourceMap.sort(Comparator.comparing(FaultDraftSourceMapEntry::faultDraftId));
            String status = ("READY".equals(draft.status()) && issues.isEmpty()) ? "READY" : "REVIEW_REQUIRED";
            FaultIsolationDraft provisional = new FaultIsolationDraft(new DocumentSummary(null, draft.documentSummary()), stepId(draft.entryStepId()), List.copyOf(mappedSteps), List.copyOf(mappedEnds), List.copyOf(unmapped), List.copyOf(issues), List.copyOf(sourceMap), status, null);
            return new FaultIsolationDraft(provisional.documentSummary(), provisional.entryStepId(), provisional.isolationSteps(), provisional.procedureEnds(), provisional.unmappedItems(), provisional.reviewIssues(), provisional.sourceMap(), provisional.status(), FaultIsolationDraftFingerprint.create(provisional));
        }
        private IsolationStepDraft step(VisionSemanticStep step) {
            List<FaultActionDraft> actions = safe(step.actions()).stream().map(action -> new FaultActionDraft(action.text(), evidence(action.sourceRegions()))).toList();
            List<FaultDraftReviewIssue> local = new ArrayList<>();
            FaultQuestionDraft question = question(step, local);
            FaultAnswerDraft answer = answer(step, local);
            if ("none".equals(step.decision().type())) add(local, review("ACTION_ONLY_STEP_REQUIRES_REVIEW", "Vision Step 没有可映射的 Decision。", step.id(), null, stepEvidence(step), null, List.of()));
            List<FaultDraftReviewIssue> stable = List.copyOf(local);
            return new IsolationStepDraft(stepId(step.id()), step.id(), actions, question, answer, stable.isEmpty() ? "READY" : "REVIEW_REQUIRED", stable, stepEvidence(step));
        }
        private FaultQuestionDraft question(VisionSemanticStep step, List<FaultDraftReviewIssue> local) {
            if ("none".equals(step.decision().type())) return null;
            List<Evidence> refs = evidence(step.decision().sourceRegions());
            if (StringUtils.hasText(step.decision().question())) return new FaultQuestionDraft(step.decision().question(), "EXPLICIT_QUESTION", refs);
            if (StringUtils.hasText(step.decision().criterion())) return new FaultQuestionDraft(step.decision().criterion(), "CRITERION", refs);
            add(local, review("QUESTION_MISSING", "Vision Decision 未提供 question 或 criterion。", step.id(), null, refs, null, List.of()));
            return new FaultQuestionDraft(null, "MISSING", refs);
        }
        private FaultAnswerDraft answer(VisionSemanticStep step, List<FaultDraftReviewIssue> local) {
            if ("yesNo".equals(step.decision().type())) {
                List<VisionSemanticBranch> branches = safe(step.branches());
                VisionSemanticBranch yes = branches.stream().filter(item -> "yes".equals(item.answerRole())).findFirst().orElse(null);
                VisionSemanticBranch no = branches.stream().filter(item -> "no".equals(item.answerRole())).findFirst().orElse(null);
                if (branches.size() != 2 || yes == null || no == null) add(local, review("YES_NO_ROLE_AMBIGUOUS", "Vision yesNo 分支无法确定唯一 yes/no 对。", step.id(), null, branchEvidence(branches), null, List.of()));
                return new FaultAnswerDraft("YES_NO", yes == null ? null : link(step, branches.indexOf(yes), yes, local), no == null ? null : link(step, branches.indexOf(no), no, local), List.of());
            }
            if ("choice".equals(step.decision().type())) {
                List<FaultAnswerLinkDraft> choices = new ArrayList<>(); List<VisionSemanticBranch> branches = safe(step.branches());
                for (int index = 0; index < branches.size(); index++) choices.add(link(step, index, branches.get(index), local));
                return new FaultAnswerDraft("CHOICES", null, null, List.copyOf(choices));
            }
            return null;
        }
        private FaultAnswerLinkDraft link(VisionSemanticStep owner, int index, VisionSemanticBranch branch, List<FaultDraftReviewIssue> local) {
            List<Evidence> refs = branchEvidence(branch);
            if (branch.transitionAction() != null) {
                String text = branch.transitionAction().text();
                FaultDraftReviewIssue issue = review("UNMAPPED_BRANCH_ADDITIONAL_ACTION", "Branch 附加动作不能直接映射到 Fault 标准组件。", owner.id(), index, refs, text, List.of()); add(local, issue);
                unmapped.add(new FaultUnmappedItem("BRANCH_ADDITIONAL_ACTION", owner.id(), text, refs));
            }
            String type = "UNRESOLVED"; String target = null; List<String> candidates = List.of();
            if (branch.target() != null && "step".equals(branch.target().type()) && steps.containsKey(branch.target().refId())) { type = "STEP"; target = stepId(branch.target().refId()); }
            else if (branch.target() != null && "end".equals(branch.target().type()) && ends.containsKey(branch.target().refId())) { type = "END"; target = endId(branch.target().refId()); }
            else { if (branch.target() != null && StringUtils.hasText(branch.target().refId())) candidates = List.of(branch.target().refId()); add(local, review("TARGET_UNRESOLVED", "Vision Branch target 无法映射。", owner.id(), index, refs, branch.condition(), candidates)); }
            List<FaultDraftReviewIssue> linkIssues = issues.stream().filter(issue -> owner.id().equals(issue.sourceSemanticStepId()) && Integer.valueOf(index).equals(issue.branchIndex())).toList();
            return new FaultAnswerLinkDraft(branch.condition(), target, type, candidates, linkIssues.isEmpty() ? "READY" : "REVIEW_REQUIRED", linkIssues, refs);
        }
        private IsolationProcedureEndDraft end(VisionProcedureEnd end) {
            List<FaultActionDraft> actions = safe(end.actions()).stream().map(action -> new FaultActionDraft(action.text(), evidence(action.sourceRegions()))).toList();
            List<Evidence> refs = merge(evidence(end.sourceRegions()), actions.stream().flatMap(action -> action.sourceRefs().stream()).toList());
            return new IsolationProcedureEndDraft(endId(end.id()), null, null, "结束", actions, refs);
        }
        private List<Evidence> stepEvidence(VisionSemanticStep step) { List<Evidence> refs = new ArrayList<>(); for (VisionSemanticAction action : safe(step.actions())) refs.addAll(evidence(action.sourceRegions())); refs.addAll(evidence(step.decision().sourceRegions())); refs.addAll(evidence(step.sourceRegions())); return distinct(refs); }
        private List<Evidence> branchEvidence(VisionSemanticBranch branch) { List<Evidence> refs = new ArrayList<>(evidence(branch.sourceRegions())); if (branch.transitionAction() != null) refs.addAll(evidence(branch.transitionAction().sourceRegions())); return distinct(refs); }
        private List<Evidence> branchEvidence(List<VisionSemanticBranch> branches) { List<Evidence> refs = new ArrayList<>(); for (VisionSemanticBranch branch : branches) refs.addAll(branchEvidence(branch)); return distinct(refs); }
        private List<Evidence> evidence(List<String> ids) { List<Evidence> refs = new ArrayList<>(); for (String id : safe(ids)) { VisionSourceRegion region = regions.get(id); if (region != null) refs.add(new Evidence("VISION::" + id, region.sourceText())); } return distinct(refs); }
        private List<Evidence> merge(List<Evidence> first, List<Evidence> second) { List<Evidence> all = new ArrayList<>(first); all.addAll(second); return distinct(all); }
        private List<Evidence> distinct(List<Evidence> refs) { LinkedHashMap<String, Evidence> values = new LinkedHashMap<>(); for (Evidence ref : refs) values.putIfAbsent(ref.cellId(), ref); return List.copyOf(values.values()); }
        private void add(List<FaultDraftReviewIssue> local, FaultDraftReviewIssue issue) { local.add(issue); issues.add(issue); }
        private FaultDraftReviewIssue review(String code, String message, String step, Integer branch, List<Evidence> refs, String text, List<String> candidates) { return new FaultDraftReviewIssue(code, message, step, branch, refs, text, candidates); }
        private static String stepId(String id) { return id == null ? null : "FSTEP-" + id; }
        private static String endId(String id) { return "FEND-" + id; }
        private static <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
    }
}
