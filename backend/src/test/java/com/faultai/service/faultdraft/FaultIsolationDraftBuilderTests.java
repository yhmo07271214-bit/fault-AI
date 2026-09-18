package com.faultai.service.faultdraft;

import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.RawMergeInfo;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.document.TableRow;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.DocumentSummary;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticAction;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.dto.semantic.SemanticDecision;
import com.faultai.dto.semantic.SemanticSubject;
import com.faultai.service.ai.SemanticDraftValidator;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FaultIsolationDraftBuilderTests {
    private final FaultIsolationDraftBuilder builder = new FaultIsolationDraftBuilder(new SemanticDraftValidator());

    @Test
    void mapsExplicitQuestionYesNoStepAndEndTargetsToReadyDraft() {
        LogicalStep next = step("STEP-2", "复测", new SemanticDecision("choice", "状态", null, List.of(ref(1))),
                List.of(branch("完成", null, null, end("完成处置"))));
        LogicalStep first = step("STEP-1", "检查供电", new SemanticDecision("yesNo", "是否供电正常？", null, List.of(ref(0))), List.of(
                branch("满足", "yes", null, target("STEP-2")), branch("不满足", "no", null, end("更换电源"))));

        FaultIsolationDraft draft = build(first, next);

        assertThat(draft.status()).isEqualTo("READY");
        assertThat(draft.entryStepId()).isEqualTo("FSTEP-STEP-1");
        assertThat(draft.isolationSteps()).hasSize(2);
        assertThat(draft.isolationSteps().get(0).question().sourceType()).isEqualTo("EXPLICIT_QUESTION");
        assertThat(draft.isolationSteps().get(0).answer().yesAnswer().targetRefId()).isEqualTo("FSTEP-STEP-2");
        assertThat(draft.isolationSteps().get(0).answer().noAnswer().targetType()).isEqualTo("END");
        assertThat(draft.procedureEnds()).extracting(end -> end.id()).contains("FEND-STEP-1-B1", "FEND-STEP-2-B0");
        assertThat(draft.sourceMap()).anyMatch(entry -> entry.faultDraftId().equals("FSTEP-STEP-1") && entry.sourceRefs().contains(ref(0)));
    }

    @Test
    void usesCriterionWithoutRewritingAndFlagsMissingQuestion() {
        LogicalStep criterion = step("STEP-1", "测量电压", new SemanticDecision("yesNo", null, "电压在额定范围", List.of(ref(0))), List.of(
                branch("范围内", "yes", null, end("完成")), branch("范围外", "no", null, end("更换模块"))));
        LogicalStep missing = step("STEP-2", "检查端子", new SemanticDecision("choice", null, null, List.of(ref(1))),
                List.of(branch("松动", null, null, end("紧固端子"))));

        FaultIsolationDraft draft = build(criterion, missing);

        assertThat(draft.isolationSteps().get(0).question().text()).isEqualTo("电压在额定范围");
        assertThat(draft.isolationSteps().get(0).question().sourceType()).isEqualTo("CRITERION");
        assertThat(draft.isolationSteps().get(1).question().sourceType()).isEqualTo("MISSING");
        assertThat(draft.reviewIssues()).anyMatch(issue -> issue.code().equals("QUESTION_MISSING"));
    }

    @Test
    void preservesAmbiguousYesNoInsteadOfGuessingRoles() {
        LogicalStep step = step("STEP-1", "检查信号", new SemanticDecision("yesNo", "是否正常", null, List.of(ref(0))), List.of(
                branch("有信号", null, null, end("完成")), branch("无信号", null, null, end("检修"))));

        FaultIsolationDraft draft = build(step);

        assertThat(draft.status()).isEqualTo("REVIEW_REQUIRED");
        assertThat(draft.isolationSteps().get(0).answer().yesAnswer()).isNull();
        assertThat(draft.reviewIssues()).anyMatch(issue -> issue.code().equals("YES_NO_ROLE_AMBIGUOUS"));
    }

    @Test
    void mapsChoicesAndRetainsMissingChoiceAndUnresolvedTargetForReview() {
        LogicalStep step = step("STEP-1", "读取指示灯", new SemanticDecision("choice", "状态", null, List.of(ref(0))), List.of(
                branch("常亮", null, null, end("完成")), branch(null, null, null, unresolved("STEP-2"))));

        FaultIsolationDraft draft = build(step);

        assertThat(draft.isolationSteps().get(0).answer().type()).isEqualTo("CHOICES");
        assertThat(draft.isolationSteps().get(0).answer().choices()).hasSize(2);
        assertThat(draft.isolationSteps().get(0).answer().choices().get(1).targetType()).isEqualTo("UNRESOLVED");
        assertThat(draft.reviewIssues()).extracting(issue -> issue.code()).contains("CHOICE_TEXT_MISSING", "TARGET_UNRESOLVED");
        assertThat(draft.reviewIssues()).filteredOn(issue -> issue.code().equals("TARGET_UNRESOLVED")
                && "STEP-1".equals(issue.sourceSemanticStepId()) && Integer.valueOf(1).equals(issue.branchIndex())).hasSize(1);
    }

    @Test
    void treatsExplicitOutOfTableActionAsTheCurrentScopeEndWithoutReview() {
        LogicalStep step = step("STEP-1", "检查供电", new SemanticDecision("choice", "状态", null, List.of(ref(0))),
                List.of(branch("未满足", null, null, end("执行资料范围外处置"))));

        FaultIsolationDraft draft = build(step);

        assertThat(draft.status()).isEqualTo("READY");
        assertThat(draft.isolationSteps().get(0).answer().choices().get(0).targetType()).isEqualTo("END");
        assertThat(draft.procedureEnds().get(0).actions().get(0).text()).isEqualTo("执行资料范围外处置");
    }

    @Test
    void permitsFanOutFanInAndCyclesWithoutDuplicatingSteps() {
        LogicalStep one = step("STEP-1", "检查 A", new SemanticDecision("choice", "状态", null, List.of(ref(0))), List.of(
                branch("到 B", null, null, target("STEP-2")), branch("到 C", null, null, target("STEP-3"))));
        LogicalStep two = step("STEP-2", "检查 B", new SemanticDecision("choice", "状态", null, List.of(ref(1))),
                List.of(branch("汇聚", null, null, target("STEP-4"))));
        LogicalStep three = step("STEP-3", "检查 C", new SemanticDecision("choice", "状态", null, List.of(ref(2))),
                List.of(branch("汇聚", null, null, target("STEP-4"))));
        LogicalStep four = step("STEP-4", "检查 D", new SemanticDecision("choice", "状态", null, List.of(ref(3))), List.of(
                branch("重试", null, null, target("STEP-1")), branch("结束", null, null, end("完成"))));

        FaultIsolationDraft draft = build(one, two, three, four);

        assertThat(draft.isolationSteps()).hasSize(4);
        assertThat(draft.isolationSteps().stream().flatMap(item -> item.answer().choices().stream())
                .filter(link -> "FSTEP-STEP-4".equals(link.targetRefId()))).hasSize(2);
        assertThat(draft.isolationSteps().get(3).answer().choices().get(0).targetRefId()).isEqualTo("FSTEP-STEP-1");
    }

    @Test
    void retainsTransitionActionOnlyAsUnmappedReviewMetadata() {
        LogicalStep next = step("STEP-2", "复测", new SemanticDecision("choice", "状态", null, List.of(ref(1))),
                List.of(branch("完成", null, null, end("结束"))));
        LogicalStep source = step("STEP-1", "检查接地", new SemanticDecision("yesNo", "是否松动", null, List.of(ref(0))), List.of(
                branch("松动", "yes", new SemanticAction("重新紧固", List.of(ref(0))), target("STEP-2")),
                branch("正常", "no", null, end("结束"))));

        FaultIsolationDraft draft = build(source, next);

        assertThat(draft.status()).isEqualTo("REVIEW_REQUIRED");
        assertThat(draft.isolationSteps()).hasSize(2);
        assertThat(draft.isolationSteps().get(0).reviewStatus()).isEqualTo("REVIEW_REQUIRED");
        assertThat(draft.isolationSteps().get(0).actions().get(0).text()).doesNotContain("重新紧固");
        assertThat(draft.reviewIssues()).anyMatch(issue -> issue.code().equals("UNMAPPED_BRANCH_ADDITIONAL_ACTION") && issue.relatedText().equals("重新紧固"));
        assertThat(draft.unmappedItems()).anyMatch(item -> item.type().equals("BRANCH_ADDITIONAL_ACTION"));
    }

    @Test
    void retainsActionOnlyStepsForReviewAndProducesStableFingerprint() {
        LogicalStep pure = step("STEP-1", "重新插接连接器", new SemanticDecision("none", null, null, List.of(ref(0))),
                List.of(branch("继续", null, null, target("STEP-2"))));
        LogicalStep next = step("STEP-2", "检查通信", new SemanticDecision("choice", "结果", null, List.of(ref(1))),
                List.of(branch("完成", null, null, end("结束"))));

        FaultIsolationDraft first = build(pure, next);
        FaultIsolationDraft second = build(pure, next);

        assertThat(first.status()).isEqualTo("REVIEW_REQUIRED");
        assertThat(first.reviewIssues()).anyMatch(issue -> issue.code().equals("ACTION_ONLY_STEP_REQUIRES_REVIEW"));
        assertThat(first.unmappedItems()).anyMatch(item -> item.type().equals("ACTION_ONLY_STEP"));
        assertThat(first.fingerprint()).isEqualTo(second.fingerprint());
    }

    private FaultIsolationDraft build(LogicalStep... steps) {
        return builder.build(new FaultSemanticDraft(new DocumentSummary("F-1", "测试故障"), List.of(steps), List.of()), document());
    }

    private LogicalStep step(String id, String action, SemanticDecision decision, List<SemanticBranch> branches) {
        Evidence evidence = "STEP-1".equals(id) ? ref(0) : "STEP-2".equals(id) ? ref(1) : "STEP-3".equals(id) ? ref(2) : ref(3);
        return new LogicalStep(id, null, id, new SemanticSubject("对象", List.of(evidence)), new SemanticAction(action, List.of(evidence)),
                decision, branches, List.of(), 0.9, List.of());
    }

    private SemanticBranch branch(String condition, String answerRole, SemanticAction transitionAction, BranchTarget target) {
        return new SemanticBranch(condition, answerRole, transitionAction, target, List.of(ref(0)), 0.9, List.of());
    }
    private BranchTarget target(String stepId) { return new BranchTarget("step", stepId, null, List.of()); }
    private BranchTarget end(String text) { return new BranchTarget("end", null, text, List.of()); }
    private BranchTarget unresolved(String... candidates) { return new BranchTarget("unresolved", null, null, List.of(candidates)); }
    private Evidence ref(int column) { return new Evidence("t0-r0-c" + column, "单元格 " + column); }

    private ParsedDocumentResponse document() {
        List<TableCell> cells = java.util.stream.IntStream.range(0, 4).mapToObj(column ->
                new TableCell("t0-r0-c" + column, 0, column, "单元格 " + column, List.of("单元格 " + column), 1, 1, false,
                        new RawMergeInfo(null, null, null))).toList();
        TableBlock table = new TableBlock("t0", 0, 0, 1, 4, List.of(new TableRow(0, cells)));
        return new ParsedDocumentResponse("test", "test.docx", 1, 1, List.<DocumentBlock>of(table));
    }
}
