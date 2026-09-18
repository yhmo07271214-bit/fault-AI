package com.faultai.service.ai;

import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticBranch;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import com.faultai.service.debug.DebugTrace;
import com.faultai.service.debug.DebugTraceContext;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Replaces model-local references with source-location-derived, stable Step IDs. */
@Component
public class StableStepIdNormalizer {
    private static final Pattern CELL_ID = Pattern.compile("t(\\d+)-r(\\d+)-c(\\d+)");

    public FaultSemanticDraft normalize(FaultSemanticDraft draft, String rawModelResponse) {
        if (draft == null || draft.steps() == null) return draft;

        List<String> issues = new ArrayList<>();
        Map<String, String> stableIdByLocalId = new HashMap<>();
        Set<String> stableIds = new HashSet<>();
        for (LogicalStep step : draft.steps()) {
            if (step == null || !StringUtils.hasText(step.aiLocalId())) {
                issues.add("每个 AI Logical Step 必须提供唯一且非空的 aiLocalId。");
                continue;
            }
            String stableId = stableId(step, issues);
            if (stableId == null) continue;
            if (stableIdByLocalId.putIfAbsent(step.aiLocalId(), stableId) != null) {
                issues.add("AI 返回了重复的 aiLocalId：" + step.aiLocalId() + "。");
            }
            if (!stableIds.add(stableId)) {
                issues.add("多个 Logical Step 使用相同的 action 来源位置，无法生成唯一稳定 Step ID：" + stableId + "。");
            }
        }
        if (!issues.isEmpty()) throw invalid(rawModelResponse, issues);
        DebugTrace trace = DebugTraceContext.current();
        if (trace != null) {
            trace.stage(7, "STABLE_ID_NORMALIZE");
            stableIdByLocalId.forEach((localId, stableId) -> trace.line("STABLE_ID_MAP " + localId + " -> " + stableId));
        }

        List<LogicalStep> normalized = new ArrayList<>();
        for (LogicalStep step : draft.steps()) {
            List<SemanticBranch> branches = new ArrayList<>();
            for (SemanticBranch branch : step.branches() == null ? List.<SemanticBranch>of() : step.branches()) {
                if (branch == null || branch.target() == null) {
                    branches.add(branch);
                    continue;
                }
                if ("unresolved".equals(branch.target().type())) {
                    List<String> candidates = branch.target().candidateStepIds() == null ? List.of() : branch.target().candidateStepIds().stream()
                            .map(candidate -> stableIdByLocalId.getOrDefault(candidate, candidate)).toList();
                    branches.add(new SemanticBranch(branch.condition(), branch.answerRole(), branch.transitionAction(),
                            new BranchTarget("unresolved", null, null, candidates), branch.evidence(), branch.confidence(), branch.issues()));
                    continue;
                }
                if (!"step".equals(branch.target().type())) {
                    branches.add(branch);
                    continue;
                }
                String targetStableId = stableIdByLocalId.get(branch.target().stepId());
                if (targetStableId == null) {
                    if (trace != null) trace.line("TARGET_UNRESOLVED source=" + step.aiLocalId() + " target.aiLocalId=" + branch.target().stepId());
                    branches.add(new SemanticBranch(branch.condition(), branch.answerRole(), branch.transitionAction(),
                            new BranchTarget("unresolved", null, null, List.of()), branch.evidence(), branch.confidence(), branch.issues()));
                    continue;
                }
                if (trace != null) trace.line("TARGET_REWRITE source=" + step.aiLocalId() + " target.aiLocalId=" + branch.target().stepId() + " -> target.stableId=" + targetStableId);
                branches.add(new SemanticBranch(branch.condition(), branch.answerRole(), branch.transitionAction(),
                        new BranchTarget("step", targetStableId, null, List.of()), branch.evidence(), branch.confidence(), branch.issues()));
            }
            String stableId = stableIdByLocalId.get(step.aiLocalId());
            normalized.add(new LogicalStep(stableId, null, step.sourceStepLabel(), step.subject(), step.action(),
                    step.decision(), List.copyOf(branches), step.context(), step.confidence(), step.issues()));
        }
        if (!issues.isEmpty()) throw invalid(rawModelResponse, issues);
        FaultSemanticDraft result = new FaultSemanticDraft(draft.documentSummary(), List.copyOf(normalized), draft.issues());
        if (trace != null) trace.json("Semantic Draft After Stable-ID Normalize", result, new ObjectMapper());
        return result;
    }

    private String stableId(LogicalStep step, List<String> issues) {
        if (step.action() == null || step.action().evidence() == null || step.action().evidence().isEmpty()) {
            issues.add("Step " + step.aiLocalId() + " 缺少 action evidence，无法生成稳定 Step ID。");
            return null;
        }
        List<String> locations = step.action().evidence().stream()
                .map(Evidence::cellId)
                .filter(StringUtils::hasText)
                .map(this::sourceLocation)
                .distinct()
                .sorted(Comparator.naturalOrder())
                .toList();
        if (locations.isEmpty()) {
            issues.add("Step " + step.aiLocalId() + " 的 action evidence 没有可用源单元格，无法生成稳定 Step ID。");
            return null;
        }
        return "STEP-" + String.join("__", locations);
    }

    private String sourceLocation(String cellId) {
        Matcher matcher = CELL_ID.matcher(cellId);
        if (!matcher.matches()) return "CELL-" + cellId.replaceAll("[^A-Za-z0-9]+", "-");
        return "T" + matcher.group(1) + "-R" + matcher.group(2) + "-C" + matcher.group(3);
    }

    private InvalidSemanticDraftException invalid(String rawModelResponse, List<String> issues) {
        return new InvalidSemanticDraftException("AI 返回结果无法生成稳定 Step ID。", rawModelResponse, List.copyOf(issues), null);
    }
}
