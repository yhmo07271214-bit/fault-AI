package com.faultai.service.canonical;

import com.faultai.dto.canonical.CanonicalBranch;
import com.faultai.dto.canonical.CanonicalEnd;
import com.faultai.dto.canonical.CanonicalFaultFlow;
import com.faultai.dto.canonical.CanonicalStep;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class CanonicalFaultFlowValidator {
    public void validate(CanonicalFaultFlow flow) {
        List<String> issues = new ArrayList<>();
        boolean reviewRequired = "REVIEW_REQUIRED".equals(flow.status());
        if (!reviewRequired && !"READY".equals(flow.status())) issues.add("Canonical status 必须为 READY 或 REVIEW_REQUIRED。");
        Set<String> stepIds = new HashSet<>();
        Set<String> endIds = new HashSet<>();
        Set<String> branchIds = new HashSet<>();
        for (CanonicalStep step : flow.steps()) {
            if (!stepIds.add(step.id())) issues.add("Canonical Step ID 不唯一：" + step.id());
            if (!StringUtils.hasText(step.action().text())) issues.add("Canonical Step action.text 不能为空：" + step.id());
            if (!Set.of("yesNo", "choice").contains(step.decision().type())) issues.add("Canonical Step 不得保留 decision.none：" + step.id());
            if (!StringUtils.hasText(step.decision().questionText())) issues.add("Canonical Step questionText 不能为空：" + step.id());
            if (step.branches().isEmpty()) issues.add("Canonical Step 至少需要一个 Branch：" + step.id());
            for (CanonicalBranch branch : step.branches()) {
                if (!branchIds.add(branch.id())) issues.add("Canonical Branch ID 不唯一：" + branch.id());
                if (!reviewRequired && !StringUtils.hasText(branch.condition())) issues.add("READY Canonical Branch condition 不能为空：" + branch.id());
                if (branch.target() == null || !Set.of("step", "end", "unresolved").contains(branch.target().type())
                        || (!"unresolved".equals(branch.target().type()) && !StringUtils.hasText(branch.target().id()))
                        || ("unresolved".equals(branch.target().type()) && !reviewRequired)) {
                    issues.add("Canonical Branch target 无效：" + branch.id());
                }
            }
        }
        for (CanonicalEnd end : flow.ends()) {
            if (!endIds.add(end.id())) issues.add("Canonical End ID 不唯一：" + end.id());
            if (!StringUtils.hasText(end.actionText())) issues.add("Canonical End actionText 不能为空：" + end.id());
        }
        if (!stepIds.contains(flow.entryStepId())) issues.add("entryStepId 必须存在于 Canonical Steps。");
        for (CanonicalStep step : flow.steps()) for (CanonicalBranch branch : step.branches()) {
            if (branch.target() == null) continue;
            if ("step".equals(branch.target().type()) && !stepIds.contains(branch.target().id())) issues.add("Canonical Branch 指向不存在 Step：" + branch.id());
            if ("end".equals(branch.target().type()) && !endIds.contains(branch.target().id())) issues.add("Canonical Branch 指向不存在 End：" + branch.id());
        }
        if (!issues.isEmpty()) throw new CanonicalBuildException("Canonical Fault Flow 未通过校验。", issues);
    }
}
