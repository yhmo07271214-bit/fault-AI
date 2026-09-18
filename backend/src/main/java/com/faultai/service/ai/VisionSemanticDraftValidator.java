package com.faultai.service.ai;

import com.faultai.dto.vision.*;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Structural validation only. It deliberately contains no visual-shape or keyword classification rules. */
@Component
public class VisionSemanticDraftValidator {
    public List<String> validate(VisionFaultSemanticDraft draft) {
        List<String> errors = new ArrayList<>();
        if (draft == null) return List.of("Vision Semantic 为空。");
        if (!Set.of("READY", "REVIEW_REQUIRED", "FAILED").contains(draft.status())) errors.add("status 必须是 READY、REVIEW_REQUIRED 或 FAILED。");
        Set<String> stepIds = ids(draft.steps(), VisionSemanticStep::id, "Step", errors);
        Set<String> endIds = ids(draft.procedureEnds(), VisionProcedureEnd::id, "End", errors);
        Set<String> regionIds = ids(draft.sourceRegions(), VisionSourceRegion::id, "Source region", errors);
        if (!"FAILED".equals(draft.status()) && (!StringUtils.hasText(draft.entryStepId()) || !stepIds.contains(draft.entryStepId()))) errors.add("entryStepId 必须引用一个 Step。");
        for (VisionSourceRegion region : safe(draft.sourceRegions())) {
            if (region.x() < 0 || region.y() < 0 || region.width() <= 0 || region.height() <= 0 || region.x() + region.width() > 1 || region.y() + region.height() > 1) errors.add("Source region " + region.id() + " 的坐标必须在 0~1 内。");
        }
        for (VisionSemanticStep step : safe(draft.steps())) {
            referenced(step.sourceRegions(), regionIds, "Step " + step.id(), errors);
            if (step.decision() == null) { errors.add("Step " + step.id() + " 缺少 decision。"); continue; }
            referenced(step.decision().sourceRegions(), regionIds, "Decision " + step.id(), errors);
            for (VisionSemanticAction action : safe(step.actions())) referenced(action.sourceRegions(), regionIds, "Action " + step.id(), errors);
            for (VisionSemanticBranch branch : safe(step.branches())) {
                if (branch.target() == null) { errors.add("Step " + step.id() + " 的 branch 缺少 target。"); continue; }
                if ("step".equals(branch.target().type()) && !stepIds.contains(branch.target().refId())) errors.add("Step " + step.id() + " 引用了不存在的目标 Step：" + branch.target().refId());
                if ("end".equals(branch.target().type()) && !endIds.contains(branch.target().refId())) errors.add("Step " + step.id() + " 引用了不存在的目标 End：" + branch.target().refId());
                if (!Set.of("step", "end", "unresolved").contains(branch.target().type())) errors.add("Step " + step.id() + " 的 branch target type 无效。");
                referenced(branch.sourceRegions(), regionIds, "Branch " + step.id(), errors);
                if (branch.transitionAction() != null) referenced(branch.transitionAction().sourceRegions(), regionIds, "Transition action " + step.id(), errors);
            }
        }
        for (VisionProcedureEnd end : safe(draft.procedureEnds())) { referenced(end.sourceRegions(), regionIds, "End " + end.id(), errors); for (VisionSemanticAction a : safe(end.actions())) referenced(a.sourceRegions(), regionIds, "End action " + end.id(), errors); }
        for (VisionReviewIssue issue : safe(draft.reviewIssues())) referenced(issue.sourceRegions(), regionIds, "Review issue " + issue.code(), errors);
        if (!"FAILED".equals(draft.status()) && stepIds.isEmpty()) errors.add("无法形成基本流程拓扑：未找到步骤。");
        return List.copyOf(errors);
    }
    private <T> Set<String> ids(List<T> values, java.util.function.Function<T, String> get, String kind, List<String> errors) { Set<String> ids = new HashSet<>(); for (T value : safe(values)) { String id = get.apply(value); if (!StringUtils.hasText(id) || !ids.add(id)) errors.add(kind + " ID 缺失或重复：" + id); } return ids; }
    private void referenced(List<String> refs, Set<String> valid, String label, List<String> errors) { for (String ref : safe(refs)) if (!valid.contains(ref)) errors.add(label + " 引用了不存在的 sourceRegion：" + ref); }
    private <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
}
