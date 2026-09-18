package com.faultai.service.faultxml;

import com.faultai.dto.faultdraft.FaultActionDraft;
import com.faultai.dto.faultdraft.FaultAnswerDraft;
import com.faultai.dto.faultdraft.FaultAnswerLinkDraft;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.faultdraft.IsolationProcedureEndDraft;
import com.faultai.dto.faultdraft.IsolationStepDraft;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Deterministic gate for the final, read-only XML compiler. */
@Component
public class FaultXmlDraftValidator {
    public List<String> validate(FaultIsolationDraft draft) {
        List<String> issues = new ArrayList<>();
        if (draft == null) return List.of("缺少 FaultIsolationDraft，无法生成最终 XML。");
        if (!"READY".equals(draft.status())) issues.add("当前 Fault Draft 未处于 READY 状态，暂不能生成最终 XML。");
        if (hasItems(draft.reviewIssues())) issues.add("当前 Fault Draft 仍有待复核项，暂不能生成最终 XML。");
        if (hasItems(draft.unmappedItems())) issues.add("当前 Fault Draft 含有未映射内容，暂不能生成最终 XML。");

        List<IsolationStepDraft> steps = safe(draft.isolationSteps());
        List<IsolationProcedureEndDraft> ends = safe(draft.procedureEnds());
        if (steps.isEmpty()) issues.add("Fault Draft 至少需要一个 isolationStep。");
        Set<String> ids = new HashSet<>();
        Set<String> stepIds = new HashSet<>();
        Set<String> endIds = new HashSet<>();
        for (IsolationStepDraft step : steps) {
            if (step == null || !StringUtils.hasText(step.id())) { issues.add("存在缺少 ID 的 isolationStep。"); continue; }
            if (!ids.add(step.id())) issues.add("Step / End ID 不唯一：" + step.id());
            stepIds.add(step.id());
        }
        for (IsolationProcedureEndDraft end : ends) {
            if (end == null || !StringUtils.hasText(end.id())) { issues.add("存在缺少 ID 的 isolationProcedureEnd。"); continue; }
            if (!ids.add(end.id())) issues.add("Step / End ID 不唯一：" + end.id());
            endIds.add(end.id());
        }
        if (!StringUtils.hasText(draft.entryStepId()) || !stepIds.contains(draft.entryStepId())) issues.add("entryStepId 必须存在于 isolationSteps。");

        for (IsolationStepDraft step : steps) validateStep(step, stepIds, endIds, issues);
        for (IsolationProcedureEndDraft end : ends) {
            if (end == null || !StringUtils.hasText(end.id())) continue;
            validateActions(end.actions(), "End " + end.id(), issues);
        }
        return issues;
    }

    private void validateStep(IsolationStepDraft step, Set<String> stepIds, Set<String> endIds, List<String> issues) {
        if (step == null || !StringUtils.hasText(step.id())) return;
        validateActions(step.actions(), "Step " + step.id(), issues);
        if (step.question() == null || !StringUtils.hasText(step.question().text())) issues.add("Step question 不能为空：" + step.id());
        if (hasItems(step.reviewIssues()) || "REVIEW_REQUIRED".equals(step.reviewStatus())) issues.add("Step 仍需要复核：" + step.id());
        FaultAnswerDraft answer = step.answer();
        if (answer == null) { issues.add("Step answer 不能为空：" + step.id()); return; }
        if ("YES_NO".equals(answer.type())) {
            if (answer.yesAnswer() == null || answer.noAnswer() == null || hasItems(answer.choices())) issues.add("YES_NO answer 结构无效：" + step.id());
            validateLink(answer.yesAnswer(), step.id(), stepIds, endIds, issues);
            validateLink(answer.noAnswer(), step.id(), stepIds, endIds, issues);
        } else if ("CHOICES".equals(answer.type())) {
            if (answer.yesAnswer() != null || answer.noAnswer() != null || safe(answer.choices()).isEmpty()) issues.add("CHOICES answer 结构无效：" + step.id());
            for (FaultAnswerLinkDraft choice : safe(answer.choices())) {
                if (choice == null || !StringUtils.hasText(choice.sourceCondition())) issues.add("Choice 文本不能为空：" + step.id());
                validateLink(choice, step.id(), stepIds, endIds, issues);
            }
        } else issues.add("未知 answer.type：" + step.id());
    }

    private void validateActions(List<FaultActionDraft> actions, String owner, List<String> issues) {
        if (safe(actions).isEmpty()) { issues.add(owner + " 至少需要一个 action。"); return; }
        for (FaultActionDraft action : safe(actions)) if (action == null || !StringUtils.hasText(action.text())) issues.add(owner + " 存在空 action。");
    }
    private void validateLink(FaultAnswerLinkDraft link, String stepId, Set<String> stepIds, Set<String> endIds, List<String> issues) {
        if (link == null) { issues.add("Step 缺少分支目标：" + stepId); return; }
        if (!"READY".equals(link.reviewStatus()) || hasItems(link.reviewIssues())) issues.add("Branch 仍需要复核：" + stepId);
        if (!StringUtils.hasText(link.targetRefId()) || !Set.of("STEP", "END").contains(link.targetType())) { issues.add("Branch target 无效：" + stepId); return; }
        if ("STEP".equals(link.targetType()) && !stepIds.contains(link.targetRefId())) issues.add("Branch 指向不存在 Step：" + link.targetRefId());
        if ("END".equals(link.targetType()) && !endIds.contains(link.targetRefId())) issues.add("Branch 指向不存在 End：" + link.targetRefId());
    }
    private static boolean hasItems(List<?> values) { return values != null && !values.isEmpty(); }
    private static <T> List<T> safe(List<T> values) { return values == null ? List.of() : values; }
}
