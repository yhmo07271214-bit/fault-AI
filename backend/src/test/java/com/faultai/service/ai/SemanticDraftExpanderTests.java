package com.faultai.service.ai;

import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.document.TableRow;
import com.faultai.dto.semantic.DocumentSummary;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.ai.AiBranchTarget;
import com.faultai.dto.semantic.ai.AiSemanticBranch;
import com.faultai.dto.semantic.ai.AiSemanticDecision;
import com.faultai.dto.semantic.ai.AiSemanticStep;
import com.faultai.dto.semantic.ai.AiSemanticText;
import com.faultai.dto.semantic.ai.FaultSemanticAiDraft;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SemanticDraftExpanderTests {
    private final SemanticDraftExpander expander = new SemanticDraftExpander();
    private final AiSemanticText firstText = text("检查电源", "t0-r0-c0");
    private final AiSemanticText secondText = text("完成检查", "t0-r1-c0");

    @Test
    void expandsYesNoEvidenceLabelsAndReferences() {
        AiSemanticStep first = step(1, firstText, new AiSemanticDecision("yesNo", " 是否供电？ ", " ", List.of("t0-r0-c0")),
                List.of(branch(null, "yes", targetStep(4)), branch(null, "no", targetEnd("结束检查"))));
        AiSemanticStep second = step(4, secondText, null, List.of(branch("完成", null, targetEnd("结束"))));
        FaultSemanticDraft result = expand(first, second);

        assertThat(result.documentSummary().faultCode()).isEqualTo("F1");
        assertThat(result.issues()).isEmpty();
        assertThat(result.steps()).hasSize(2);
        var s1 = result.steps().get(0);
        assertThat(s1.id()).isNull();
        assertThat(s1.aiLocalId()).isEqualTo("S1");
        assertThat(s1.sourceStepLabel()).isNull();
        assertThat(s1.context()).isEmpty();
        assertThat(s1.confidence()).isNull();
        assertThat(s1.subject().evidence().get(0).sourceText()).isEqualTo("检查电源原文");
        assertThat(s1.action().evidence().get(0).sourceText()).isEqualTo("检查电源原文");
        assertThat(s1.decision().evidence().get(0).sourceText()).isEqualTo("检查电源原文");
        assertThat(s1.decision().criterion()).isNull();
        assertThat(s1.branches()).extracting(b -> b.condition()).containsExactly("是", "否");
        assertThat(s1.branches().get(0).target().stepId()).isEqualTo("S4");
    }

    @Test
    void preservesChoiceAndDoesNotFillItsMissingCondition() {
        AiSemanticStep choice = step(1, firstText, new AiSemanticDecision("choice", "状态", null, List.of("t0-r0-c0")),
                List.of(branch("异常", null, targetEnd("检修")), branch(null, null, targetEnd("复核"))));
        var result = expand(choice).steps().get(0);
        assertThat(result.decision().type()).isEqualTo("choice");
        assertThat(result.branches().get(0).condition()).isEqualTo("异常");
        assertThat(result.branches().get(0).answerRole()).isNull();
        assertThat(result.branches().get(1).condition()).isNull();
    }

    @Test
    void expandsAbsentDecisionTransitionAndUnresolvedCandidates() {
        AiSemanticBranch transition = new AiSemanticBranch("继续", null, secondText,
                new AiBranchTarget("unresolved", null, null, List.of(4)), List.of("t0-r0-c0"), List.of());
        var result = expand(step(1, firstText, null, List.of(transition)),
                step(4, secondText, null, List.of(branch("完成", null, targetEnd("结束")))));
        var first = result.steps().get(0);
        assertThat(first.decision().type()).isEqualTo("none");
        assertThat(first.decision().question()).isNull();
        assertThat(first.decision().criterion()).isNull();
        assertThat(first.decision().evidence()).isEmpty();
        assertThat(first.branches().get(0).transitionAction().text()).isEqualTo("完成检查");
        assertThat(first.branches().get(0).transitionAction().evidence().get(0).sourceText()).isEqualTo("完成检查原文");
        assertThat(first.branches().get(0).target().candidateStepIds()).containsExactly("S4");
        assertThat(result.steps()).hasSize(2);
    }

    @Test
    void convertsFlagsToFixedBlockingIssues() {
        AiSemanticBranch flagged = new AiSemanticBranch("异常", null, null, targetEnd("检修"), List.of("t0-r0-c0"),
                List.of("TRANSITION_ACTION_AMBIGUOUS"));
        AiSemanticStep step = new AiSemanticStep(1, firstText, firstText, null, List.of(flagged),
                List.of("STEP_BUSINESS_CONFLICT", "DUPLICATE_BUSINESS_STEP"));
        var result = expand(step).steps().get(0);
        assertThat(result.issues()).extracting(i -> i.code())
                .containsExactly("STEP_BUSINESS_CONFLICT", "DUPLICATE_BUSINESS_STEP");
        assertThat(result.issues()).allMatch(i -> i.severity().equals("blocking") && i.message().contains("人工复核"));
        assertThat(result.branches().get(0).issues()).singleElement().satisfies(i -> {
            assertThat(i.code()).isEqualTo("TRANSITION_ACTION_AMBIGUOUS");
            assertThat(i.severity()).isEqualTo("blocking");
            assertThat(i.message()).contains("人工复核");
        });
    }

    @Test
    void rejectsInvalidStepAndAction() {
        assertInvalid("STEP_NO_DUPLICATED", step(1, firstText, null, List.of()), step(1, secondText, null, List.of()));
        assertInvalid("STEP_NO_INVALID", step(0, firstText, null, List.of()));
        assertInvalid("TEXT_MISSING", step(1, null, null, List.of()));
        assertInvalid("TEXT_EMPTY", step(1, text(" ", "t0-r0-c0"), null, List.of()));
        assertInvalid("EVIDENCE_MISSING", step(1, new AiSemanticText("检查", List.of()), null, List.of()));
        assertInvalid("EVIDENCE_CELL_NOT_FOUND", step(1, text("检查", "missing-cell"), null, List.of()));
        assertInvalid("EVIDENCE_SOURCE_TEXT_MISSING", step(1, text("检查", "t0-r2-c0"), null, List.of()));
    }

    @Test
    void rejectsInvalidTargetCombinationsAndReferences() {
        assertInvalid("TARGET_STEP_INVALID", step(1, firstText, null, List.of(branch("继续", null,
                new AiBranchTarget("step", null, null, List.of())))));
        assertInvalid("TARGET_STEP_REFERENCE_NOT_FOUND", step(1, firstText, null, List.of(branch("继续", null, targetStep(9)))));
        assertInvalid("TARGET_END_INVALID", step(1, firstText, null, List.of(branch("结束", null, targetEnd(" ")))));
        assertInvalid("TARGET_END_INVALID", step(1, firstText, null, List.of(branch("结束", null,
                new AiBranchTarget("end", 1, "结束", List.of())))));
        assertInvalid("TARGET_STEP_REFERENCE_NOT_FOUND", step(1, firstText, null, List.of(branch("不确定", null,
                new AiBranchTarget("unresolved", null, null, List.of(9))))));
    }

    @Test
    void rejectsUnknownOrWrongLevelFlags() {
        assertInvalid("UNKNOWN_REVIEW_FLAG", new AiSemanticStep(1, firstText, firstText, null, List.of(), List.of("UNKNOWN")));
        assertInvalid("UNKNOWN_REVIEW_FLAG", new AiSemanticStep(1, firstText, firstText, null, List.of(), List.of("TRANSITION_ACTION_AMBIGUOUS")));
        assertInvalid("UNKNOWN_REVIEW_FLAG", step(1, firstText, null, List.of(new AiSemanticBranch("结束", null, null,
                targetEnd("结束"), List.of("t0-r0-c0"), List.of("STEP_BUSINESS_CONFLICT")))));
    }

    @Test
    void deduplicatesEvidenceInFirstSeenOrder() {
        var action = new AiSemanticText("检查", List.of("t0-r1-c0", "t0-r0-c0", "t0-r1-c0"));
        var result = expand(step(1, action, null, List.of())).steps().get(0).action().evidence();
        assertThat(result).extracting(e -> e.cellId()).containsExactly("t0-r1-c0", "t0-r0-c0");
    }

    @Test
    void preservesAbsentSubjectAndRejectsInvalidBranchEvidence() {
        AiSemanticStep withoutSubject = new AiSemanticStep(1, null, firstText, null, List.of(), List.of());
        assertThat(expand(withoutSubject).steps().get(0).subject()).isNull();

        AiSemanticBranch missingEvidence = new AiSemanticBranch("结束", null, null, targetEnd("结束"), List.of(), List.of());
        assertInvalid("EVIDENCE_MISSING", step(1, firstText, null, List.of(missingEvidence)));
    }

    @Test
    void remainsCompatibleWithNormalizerAndValidator() {
        AiSemanticStep first = step(1, firstText, new AiSemanticDecision("yesNo", "是否供电", null, List.of("t0-r0-c0")),
                List.of(branch(null, "yes", targetStep(4)), branch(null, "no", targetEnd("结束检查"))));
        AiSemanticStep second = step(4, secondText, null, List.of(branch("完成", null, targetEnd("结束"))));
        FaultSemanticDraft normalized = new StableStepIdNormalizer().normalize(expand(first, second), "{}");
        assertThat(normalized.steps()).extracting(s -> s.id()).containsExactly("STEP-T0-R0-C0", "STEP-T0-R1-C0");
        assertThat(normalized.steps().get(0).branches().get(0).target().stepId()).isEqualTo("STEP-T0-R1-C0");
        assertThat(new SemanticDraftValidator().validate(normalized, document()).errors()).isEmpty();
    }

    private void assertInvalid(String code, AiSemanticStep... steps) {
        assertThatThrownBy(() -> expand(steps)).isInstanceOf(InvalidSemanticAiDraftException.class)
                .hasMessageContaining(code);
    }

    private FaultSemanticDraft expand(AiSemanticStep... steps) {
        return expander.expand(new FaultSemanticAiDraft(new DocumentSummary("F1", "故障"), List.of(steps)), document());
    }

    private AiSemanticStep step(int number, AiSemanticText action, AiSemanticDecision decision, List<AiSemanticBranch> branches) {
        return new AiSemanticStep(number, firstText, action, decision, branches, List.of());
    }

    private AiSemanticBranch branch(String condition, String role, AiBranchTarget target) {
        return new AiSemanticBranch(condition, role, null, target, List.of("t0-r0-c0"), List.of());
    }

    private AiBranchTarget targetStep(int number) { return new AiBranchTarget("step", number, null, List.of()); }
    private AiBranchTarget targetEnd(String text) { return new AiBranchTarget("end", null, text, List.of()); }
    private AiSemanticText text(String value, String cellId) { return new AiSemanticText(value, List.of(cellId)); }

    private ParsedDocumentResponse document() {
        TableCell first = new TableCell("t0-r0-c0", 0, 0, "检查电源原文", List.of(), 1, 1, false, null);
        TableCell second = new TableCell("t0-r1-c0", 1, 0, "完成检查原文", List.of(), 1, 1, false, null);
        TableCell empty = new TableCell("t0-r2-c0", 2, 0, " ", List.of(), 1, 1, false, null);
        TableBlock table = new TableBlock("t0", 0, 0, 3, 1, List.of(new TableRow(0, List.of(first)),
                new TableRow(1, List.of(second)), new TableRow(2, List.of(empty))));
        return new ParsedDocumentResponse("d1", "test.docx", 0, 1, List.<DocumentBlock>of(table));
    }
}
