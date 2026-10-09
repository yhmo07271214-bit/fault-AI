package com.faultai.service.ai;

import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.document.TableRow;
import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticAction;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.dto.semantic.SemanticDecision;
import com.faultai.dto.semantic.SemanticIssue;
import com.faultai.dto.semantic.SemanticSubject;
import com.faultai.dto.semantic.ai.AiBranchTarget;
import com.faultai.dto.semantic.ai.AiSemanticBranch;
import com.faultai.dto.semantic.ai.AiSemanticDecision;
import com.faultai.dto.semantic.ai.AiSemanticStep;
import com.faultai.dto.semantic.ai.AiSemanticText;
import com.faultai.dto.semantic.ai.FaultSemanticAiDraft;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Deterministic, offline adapter from minimal model output to the existing semantic draft. */
public class SemanticDraftExpander {
    private static final Map<String, String> STEP_FLAGS = Map.of(
            "STEP_BUSINESS_CONFLICT", "AI 识别到当前 Logical Step 存在业务语义冲突，需要人工复核。",
            "DUPLICATE_BUSINESS_STEP", "AI 识别到当前 Logical Step 可能与其他步骤存在业务重复，需要人工复核。");
    private static final Map<String, String> BRANCH_FLAGS = Map.of(
            "TRANSITION_ACTION_AMBIGUOUS", "AI 无法可靠判断该分支是否包含独立过渡动作，需要人工复核。");

    public FaultSemanticDraft expand(FaultSemanticAiDraft draft, ParsedDocumentResponse document) {
        if (draft == null || draft.documentSummary() == null) fail("DOCUMENT_SUMMARY_MISSING: documentSummary 必须存在。");
        if (draft.steps() == null || draft.steps().isEmpty()) fail("STEPS_MISSING: steps 至少需要一个 Step。");
        Map<Integer, String> ids = validateStepNumbers(draft.steps());
        Map<String, TableCell> cells = buildCellIndex(document);
        List<LogicalStep> steps = new ArrayList<>();
        for (AiSemanticStep step : draft.steps()) steps.add(expandStep(step, ids, cells));
        return new FaultSemanticDraft(draft.documentSummary(), List.copyOf(steps), List.of());
    }

    private Map<Integer, String> validateStepNumbers(List<AiSemanticStep> steps) {
        Map<Integer, String> ids = new HashMap<>();
        for (int index = 0; index < steps.size(); index++) {
            AiSemanticStep step = steps.get(index);
            if (step == null || step.stepNo() == null || step.stepNo() <= 0)
                fail("STEP_NO_INVALID: steps[" + index + "] 的 stepNo 必须大于 0。");
            if (ids.putIfAbsent(step.stepNo(), "S" + step.stepNo()) != null)
                fail("STEP_NO_DUPLICATED: stepNo=" + step.stepNo() + " 重复。");
        }
        return ids;
    }

    private Map<String, TableCell> buildCellIndex(ParsedDocumentResponse document) {
        if (document == null || document.blocks() == null) fail("DOCUMENT_BLOCKS_MISSING: 缺少 Word 解析结果 blocks。");
        Map<String, TableCell> cells = new HashMap<>();
        for (DocumentBlock block : document.blocks()) {
            if (!(block instanceof TableBlock table) || table.rows() == null) continue;
            for (TableRow row : table.rows()) {
                if (row == null || row.cells() == null) continue;
                for (TableCell cell : row.cells()) {
                    if (cell != null && trimmed(cell.cellId()) != null) cells.putIfAbsent(cell.cellId(), cell);
                }
            }
        }
        return cells;
    }

    private LogicalStep expandStep(AiSemanticStep step, Map<Integer, String> ids, Map<String, TableCell> cells) {
        String location = "stepNo=" + step.stepNo();
        SemanticSubject subject = step.subject() == null ? null : new SemanticSubject(
                requiredText(step.subject(), location + " subject"),
                expandEvidence(step.subject().cellIds(), location + " subject", cells));
        SemanticAction action = expandText(step.action(), location + " action", cells);
        SemanticDecision decision = expandDecision(step.decision(), location, cells);
        if (step.branches() == null) fail("BRANCHES_MISSING: " + location + " branches 必须是数组。");
        List<SemanticBranch> branches = new ArrayList<>();
        for (int index = 0; index < step.branches().size(); index++)
            branches.add(expandBranch(step.branches().get(index), decision, location + " branch[" + index + "]", ids, cells));
        return new LogicalStep(null, ids.get(step.stepNo()), null, subject, action, decision,
                List.copyOf(branches), List.of(), null, expandReviewFlags(step.reviewFlags(), STEP_FLAGS, location));
    }

    private SemanticAction expandText(AiSemanticText value, String location, Map<String, TableCell> cells) {
        if (value == null) fail("TEXT_MISSING: " + location + " 必须存在。");
        return new SemanticAction(requiredText(value, location), expandEvidence(value.cellIds(), location, cells));
    }

    private String requiredText(AiSemanticText value, String location) {
        String text = trimmed(value.text());
        if (text == null) fail("TEXT_EMPTY: " + location + ".text 不能为空。");
        return text;
    }

    private SemanticDecision expandDecision(AiSemanticDecision value, String location, Map<String, TableCell> cells) {
        if (value == null) return new SemanticDecision("none", null, null, List.of());
        if (value.type() == null || !Set.of("yesNo", "choice").contains(value.type()))
            fail("DECISION_TYPE_INVALID: " + location + " decision.type 必须是 yesNo 或 choice。");
        return new SemanticDecision(value.type(), trimmed(value.question()), trimmed(value.criterion()),
                expandEvidence(value.cellIds(), location + " decision", cells));
    }

    private SemanticBranch expandBranch(AiSemanticBranch value, SemanticDecision decision, String location,
                                        Map<Integer, String> ids, Map<String, TableCell> cells) {
        if (value == null) fail("BRANCH_MISSING: " + location + " 不能为空。");
        String role = trimmed(value.answerRole());
        if (role != null && !Set.of("yes", "no").contains(role))
            fail("ANSWER_ROLE_INVALID: " + location + " answerRole 无效。");
        String condition = trimmed(value.condition());
        if (condition == null && "yesNo".equals(decision.type()) && role != null)
            condition = "yes".equals(role) ? "是" : "否";
        SemanticAction transition = value.transitionAction() == null ? null
                : expandText(value.transitionAction(), location + " transitionAction", cells);
        return new SemanticBranch(condition, role, transition, expandTarget(value.target(), location, ids),
                expandEvidence(value.cellIds(), location, cells), null,
                expandReviewFlags(value.reviewFlags(), BRANCH_FLAGS, location));
    }

    private BranchTarget expandTarget(AiBranchTarget target, String location, Map<Integer, String> ids) {
        if (target == null) fail("TARGET_MISSING: " + location + " target 必须存在。");
        if (target.candidateStepNos() == null) fail("TARGET_CANDIDATES_MISSING: " + location + " candidateStepNos 必须是数组。");
        String text = trimmed(target.text());
        switch (target.type() == null ? "" : target.type()) {
            case "step" -> {
                if (target.stepNo() == null || text != null || !target.candidateStepNos().isEmpty())
                    fail("TARGET_STEP_INVALID: " + location + " step target 只能包含 stepNo。");
                String id = ids.get(target.stepNo());
                if (id == null) fail("TARGET_STEP_REFERENCE_NOT_FOUND: " + location + " 引用了不存在的 stepNo=" + target.stepNo() + "。");
                return new BranchTarget("step", id, null, List.of());
            }
            case "end" -> {
                if (target.stepNo() != null || text == null || !target.candidateStepNos().isEmpty())
                    fail("TARGET_END_INVALID: " + location + " end target 只能包含非空 text。");
                return new BranchTarget("end", null, text, List.of());
            }
            case "unresolved" -> {
                if (target.stepNo() != null || text != null)
                    fail("TARGET_UNRESOLVED_INVALID: " + location + " unresolved target 不得包含 stepNo 或 text。");
                List<String> candidates = new ArrayList<>();
                for (Integer number : target.candidateStepNos()) {
                    String id = ids.get(number);
                    if (id == null) fail("TARGET_STEP_REFERENCE_NOT_FOUND: " + location + " 引用了不存在的 candidateStepNo=" + number + "。");
                    candidates.add(id);
                }
                return new BranchTarget("unresolved", null, null, List.copyOf(candidates));
            }
            default -> throw new InvalidSemanticAiDraftException("TARGET_TYPE_INVALID: " + location + " target.type 无效。");
        }
    }

    private List<Evidence> expandEvidence(List<String> cellIds, String location, Map<String, TableCell> cells) {
        if (cellIds == null || cellIds.isEmpty()) fail("EVIDENCE_MISSING: " + location + ".cellIds 至少需要一个 cellId。");
        List<Evidence> evidence = new ArrayList<>();
        for (String cellId : new LinkedHashSet<>(cellIds)) {
            if (trimmed(cellId) == null) fail("EVIDENCE_CELL_ID_EMPTY: " + location + " 包含空 cellId。");
            TableCell cell = cells.get(cellId);
            if (cell == null) fail("EVIDENCE_CELL_NOT_FOUND: " + location + " 引用了不存在的 cellId=" + cellId + "。");
            if (trimmed(cell.text()) == null) fail("EVIDENCE_SOURCE_TEXT_MISSING: " + location + " 的 cellId=" + cellId + " 无可用 sourceText。");
            evidence.add(new Evidence(cellId, cell.text()));
        }
        return List.copyOf(evidence);
    }

    private List<SemanticIssue> expandReviewFlags(List<String> flags, Map<String, String> allowed, String location) {
        if (flags == null) fail("REVIEW_FLAGS_MISSING: " + location + " reviewFlags 必须是数组。");
        List<SemanticIssue> issues = new ArrayList<>();
        for (String flag : flags) {
            String message = allowed.get(flag);
            if (message == null) fail("UNKNOWN_REVIEW_FLAG: " + location + " reviewFlags 包含未支持值 " + flag + "。");
            issues.add(new SemanticIssue(flag, "blocking", message));
        }
        return List.copyOf(issues);
    }

    private String trimmed(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static void fail(String message) { throw new InvalidSemanticAiDraftException(message); }
}
