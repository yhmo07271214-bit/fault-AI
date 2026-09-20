package com.faultai.service.ai;

import com.faultai.dto.vision.*;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Structural and output-contract validation only; it never infers business roles from keywords or visual shapes. */
@Component
public class VisionSemanticDraftValidator {
    private static final String ID_PATTERN = "[A-Za-z_][A-Za-z0-9._-]*";
    private static final String CYCLE_ISSUE_CODE = "TOPOLOGY_CYCLE_NOT_SUPPORTED";

    public List<String> validate(VisionFaultSemanticDraft draft) {
        List<String> errors = new ArrayList<>();
        if (draft == null) return List.of("Vision Semantic 为空。");

        boolean ready = "READY".equals(draft.status());
        boolean failed = "FAILED".equals(draft.status());
        if (!ready && !failed && !"REVIEW_REQUIRED".equals(draft.status())) errors.add("status 必须是 READY、REVIEW_REQUIRED 或 FAILED。");

        Set<String> stepIds = ids(draft.steps(), VisionSemanticStep::id, "Step", true, errors);
        Set<String> endIds = ids(draft.procedureEnds(), VisionProcedureEnd::id, "End", true, errors);
        Set<String> regionIds = ids(draft.sourceRegions(), VisionSourceRegion::id, "Source region", false, errors);
        if (!failed && (!StringUtils.hasText(draft.entryStepId()) || !stepIds.contains(draft.entryStepId()))) errors.add("entryStepId 必须引用一个 Step。");

        for (VisionSourceRegion region : safe(draft.sourceRegions())) {
            if (region.x() < 0 || region.y() < 0 || region.width() <= 0 || region.height() <= 0 || region.x() + region.width() > 1 || region.y() + region.height() > 1) {
                errors.add("Source region " + region.id() + " 的坐标必须在 0~1 内。");
            }
        }

        for (VisionSemanticStep step : safe(draft.steps())) {
            referenced(step.sourceRegions(), regionIds, "Step " + step.id(), errors);
            if (step.decision() == null) {
                errors.add("Step " + step.id() + " 缺少 decision。");
                continue;
            }
            referenced(step.decision().sourceRegions(), regionIds, "Decision " + step.id(), errors);
            for (VisionSemanticAction action : safe(step.actions())) referenced(action.sourceRegions(), regionIds, "Action " + step.id(), errors);
            validateDecision(step, ready, errors);
            for (VisionSemanticBranch branch : safe(step.branches())) validateBranch(step, branch, stepIds, endIds, regionIds, ready, errors);
        }

        for (VisionProcedureEnd end : safe(draft.procedureEnds())) {
            referenced(end.sourceRegions(), regionIds, "End " + end.id(), errors);
            for (VisionSemanticAction action : safe(end.actions())) referenced(action.sourceRegions(), regionIds, "End action " + end.id(), errors);
            if (ready && StringUtils.hasText(end.text()) && safe(end.actions()).isEmpty()) {
                errors.add("READY End " + end.id() + " 的非空业务内容必须保留至少一个 action。");
            }
        }
        for (VisionReviewIssue issue : safe(draft.reviewIssues())) referenced(issue.sourceRegions(), regionIds, "Review issue " + issue.code(), errors);

        if (!failed && stepIds.isEmpty()) errors.add("无法形成基本流程拓扑：未找到步骤。");
        boolean cycle = hasCycle(draft.steps());
        if (ready) {
            if (cycle) errors.add("READY 不允许业务回路；应使用 REVIEW_REQUIRED 并声明 " + CYCLE_ISSUE_CODE + "。");
            rejectStepEndSourceReuse(draft, errors);
        } else if (!failed && cycle && safe(draft.reviewIssues()).stream().noneMatch(issue -> CYCLE_ISSUE_CODE.equals(issue.code()))) {
            errors.add("检测到业务回路时必须提供 " + CYCLE_ISSUE_CODE + " review issue。");
        }
        return List.copyOf(errors);
    }

    private void validateDecision(VisionSemanticStep step, boolean ready, List<String> errors) {
        String type = step.decision().type();
        if (!isDecisionType(type)) {
            errors.add("Step " + step.id() + " 的 decision type 无效。");
            return;
        }
        if (!ready) return;
        List<VisionSemanticBranch> branches = safe(step.branches());
        if ("none".equals(type)) {
            errors.add("READY Step " + step.id() + " 不允许 decision.type=none；请在模型输出中完成逻辑归并或标记 REVIEW_REQUIRED。");
        } else if ("yesNo".equals(type)) {
            Set<String> answerRoles = new HashSet<>();
            for (VisionSemanticBranch branch : branches) answerRoles.add(branch.answerRole());
            if (branches.size() != 2 || !answerRoles.equals(Set.of("yes", "no"))) {
                errors.add("READY yesNo Step " + step.id() + " 必须恰好有一个 yes 和一个 no Branch。");
            }
        } else if (branches.size() < 2 || branches.stream().anyMatch(branch -> !StringUtils.hasText(branch.condition()) || branch.answerRole() != null)) {
            errors.add("READY choice Step " + step.id() + " 必须至少有两条带 condition 且 answerRole 为空的 Branch。");
        }
    }

    private void validateBranch(VisionSemanticStep step, VisionSemanticBranch branch, Set<String> stepIds, Set<String> endIds,
                                Set<String> regionIds, boolean ready, List<String> errors) {
        if (branch.target() == null) {
            errors.add("Step " + step.id() + " 的 branch 缺少 target。");
            return;
        }
        String type = branch.target().type();
        String refId = branch.target().refId();
        if (!isTargetType(type)) errors.add("Step " + step.id() + " 的 branch target type 无效。");
        if (StringUtils.hasText(refId) && !refId.matches(ID_PATTERN)) errors.add("Step " + step.id() + " 的 branch target refId 非法：" + refId);
        if ("step".equals(type) && !stepIds.contains(refId)) errors.add("Step " + step.id() + " 引用了不存在的目标 Step：" + refId);
        if ("end".equals(type) && !endIds.contains(refId)) errors.add("Step " + step.id() + " 引用了不存在的目标 End：" + refId);
        if (ready && "unresolved".equals(type)) errors.add("READY Step " + step.id() + " 不允许 unresolved target。");
        referenced(branch.sourceRegions(), regionIds, "Branch " + step.id(), errors);
        if (branch.transitionAction() != null) referenced(branch.transitionAction().sourceRegions(), regionIds, "Transition action " + step.id(), errors);
    }

    private void rejectStepEndSourceReuse(VisionFaultSemanticDraft draft, List<String> errors) {
        Set<String> stepRegions = new HashSet<>();
        for (VisionSemanticStep step : safe(draft.steps())) {
            stepRegions.addAll(safe(step.sourceRegions()));
            if (step.decision() != null) stepRegions.addAll(safe(step.decision().sourceRegions()));
            for (VisionSemanticAction action : safe(step.actions())) stepRegions.addAll(safe(action.sourceRegions()));
        }
        Set<String> endRegions = new HashSet<>();
        for (VisionProcedureEnd end : safe(draft.procedureEnds())) {
            endRegions.addAll(safe(end.sourceRegions()));
            for (VisionSemanticAction action : safe(end.actions())) endRegions.addAll(safe(action.sourceRegions()));
        }
        stepRegions.retainAll(endRegions);
        if (!stepRegions.isEmpty()) errors.add("READY 不允许 Step 与 Procedure End 复用同一业务 sourceRegion：" + String.join(", ", stepRegions));
    }

    private boolean hasCycle(List<VisionSemanticStep> steps) {
        Map<String, VisionSemanticStep> byId = new HashMap<>();
        for (VisionSemanticStep step : safe(steps)) if (StringUtils.hasText(step.id())) byId.putIfAbsent(step.id(), step);
        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();
        for (String id : byId.keySet()) if (hasCycle(id, byId, visiting, visited)) return true;
        return false;
    }

    private boolean hasCycle(String id, Map<String, VisionSemanticStep> byId, Set<String> visiting, Set<String> visited) {
        if (visiting.contains(id)) return true;
        if (!visited.add(id)) return false;
        visiting.add(id);
        VisionSemanticStep step = byId.get(id);
        for (VisionSemanticBranch branch : safe(step.branches())) {
            if (branch.target() != null && "step".equals(branch.target().type()) && byId.containsKey(branch.target().refId())
                    && hasCycle(branch.target().refId(), byId, visiting, visited)) return true;
        }
        visiting.remove(id);
        return false;
    }

    private <T> Set<String> ids(List<T> values, java.util.function.Function<T, String> get, String kind, boolean machineSafe, List<String> errors) {
        Set<String> ids = new HashSet<>();
        for (T value : safe(values)) {
            String id = get.apply(value);
            if (!StringUtils.hasText(id) || !ids.add(id)) errors.add(kind + " ID 缺失或重复：" + id);
            else if (machineSafe && !id.matches(ID_PATTERN)) errors.add(kind + " ID 非法：" + id);
        }
        return ids;
    }

    private void referenced(List<String> refs, Set<String> valid, String label, List<String> errors) {
        for (String ref : safe(refs)) if (!valid.contains(ref)) errors.add(label + " 引用了不存在的 sourceRegion：" + ref);
    }

    private <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
    private boolean isDecisionType(String type) { return "yesNo".equals(type) || "choice".equals(type) || "none".equals(type); }
    private boolean isTargetType(String type) { return "step".equals(type) || "end".equals(type) || "unresolved".equals(type); }
}
