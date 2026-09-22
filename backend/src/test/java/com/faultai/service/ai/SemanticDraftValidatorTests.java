package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiProperties;
import com.faultai.config.AiTraceProperties;
import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.RawMergeInfo;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.document.TableRow;
import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.DocumentSummary;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticAction;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.dto.semantic.SemanticDecision;
import com.faultai.dto.semantic.SemanticSubject;
import com.faultai.dto.semantic.SemanticIssue;
import com.faultai.service.canonical.CanonicalFaultFlowBuilder;
import com.faultai.service.canonical.CanonicalFaultFlowValidator;
import com.faultai.service.faultdraft.FaultIsolationDraftBuilder;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SemanticDraftValidatorTests {
    private final SemanticDraftValidator validator = new SemanticDraftValidator();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PromptProvider promptProvider = new PromptProvider();

    @Test
    void acceptsEvidenceAndClosedStepEndTopology() {
        var result = validator.validate(new StableStepIdNormalizer().normalize(validDraft(), "{}"), sourceDocument());

        assertThat(result.errors()).isEmpty();
        assertThat(result.topologyIssues()).isEmpty();
    }

    @Test
    void rejectsUnknownEvidenceAndUnknownTargetStep() {
        LogicalStep invalid = new LogicalStep("AI_STEP_001", null, null, null,
                new SemanticAction("检查", List.of(new Evidence("missing-cell", "检查"))),
                new SemanticDecision("none", null, null, List.of()),
                List.of(new SemanticBranch("任意状态", null, new BranchTarget("step", "AI_STEP_999", null, List.of()),
                        List.of(new Evidence("missing-cell", "任意状态")), 0.4, List.of())),
                List.of(), 0.4, List.of());
        FaultSemanticDraft draft = new FaultSemanticDraft(new DocumentSummary(null, null), List.of(invalid), List.of());

        assertThat(validator.validate(draft, sourceDocument()).errors()).hasSize(2);
    }

    @Test
    void reportsTopologyWarningsWithoutRejectingTheDraft() {
        Evidence evidence = new Evidence("t0-r0-c0", "检查电源");
        LogicalStep unclosed = new LogicalStep("AI_STEP_001", null, null, null,
                new SemanticAction("检查电源", List.of(evidence)), new SemanticDecision("none", null, null, List.of()),
                List.of(), List.of(), 0.8, List.of());

        var result = validator.validate(new FaultSemanticDraft(new DocumentSummary(null, null), List.of(unclosed), List.of()), sourceDocument());

        assertThat(result.errors()).isEmpty();
        assertThat(result.topologyIssues()).anyMatch(issue -> issue.message().contains("未发现可到达的 End"));
    }

    @Test
    void validatesTransitionActionEvidenceAndPreventsDuplicateEndText() {
        Evidence evidence = new Evidence("t0-r0-c0", "执行处置");
        LogicalStep step = new LogicalStep("AI_STEP_001", null, null, null,
                new SemanticAction("检查", List.of(evidence)), new SemanticDecision("yesNo", null, null, List.of()),
                List.of(new SemanticBranch("条件成立", new SemanticAction("执行处置", List.of(evidence)),
                        new BranchTarget("end", null, "执行处置", List.of()), List.of(evidence), 0.8, List.of())),
                List.of(), 0.8, List.of());

        var result = validator.validate(new FaultSemanticDraft(new DocumentSummary(null, null), List.of(step), List.of()), sourceDocument());

        assertThat(result.errors()).anyMatch(issue -> issue.contains("不得与 transitionAction 重复"));
    }

    @Test
    void rejectsEndWithoutItsOwnFinalText() {
        Evidence evidence = new Evidence("t0-r0-c0", "更换风扇");
        LogicalStep step = new LogicalStep("STEP-T0-R0-C0", null, null, null,
                new SemanticAction("检查", List.of(evidence)), new SemanticDecision("none", null, null, List.of()),
                List.of(new SemanticBranch("故障成立", new SemanticAction("更换风扇", List.of(evidence)),
                        new BranchTarget("end", null, null, List.of()), List.of(evidence), 0.8, List.of())),
                List.of(), 0.8, List.of());

        var result = validator.validate(new FaultSemanticDraft(new DocumentSummary(null, null), List.of(step), List.of()), sourceDocument());

        assertThat(result.errors()).anyMatch(issue -> issue.contains("end target 必须有非空 text"));
    }

    @Test
    void schemaRequiresTheOptionalTransitionActionField() {
        var required = FaultSemanticDraftSchema.json(objectMapper)
                .at("/properties/steps/items/properties/branches/items/required");

        assertThat(required.toString()).contains("transitionAction");
        assertThat(required.toString()).contains("answerRole");
        assertThat(FaultSemanticDraftSchema.json(objectMapper).at("/properties/steps/minItems").asInt()).isEqualTo(1);
    }

    @Test
    void rejectsEmptyStepsDuringSemanticValidationBeforeFaultDraftBuild() throws Exception {
        FaultSemanticDraft empty = new FaultSemanticDraft(new DocumentSummary("T", "test"), List.of(), List.of());
        assertThat(validator.validate(empty, sourceDocument()).errors())
                .containsExactly("SEMANTIC_STEPS_EMPTY: AI 返回的 Fault Semantic Draft 不包含任何 Logical Step，无法继续构建故障流程。");

        AtomicBoolean faultDraftBuilt = new AtomicBoolean(false);
        FaultIsolationDraftBuilder trackingFaultDraftBuilder = new FaultIsolationDraftBuilder(validator) {
            @Override
            public com.faultai.dto.faultdraft.FaultIsolationDraft build(FaultSemanticDraft draft, ParsedDocumentResponse document) {
                faultDraftBuilt.set(true);
                return super.build(draft, document);
            }
        };
        String rawDraft = objectMapper.writeValueAsString(empty);
        AiSemanticRecognitionService service = new AiSemanticRecognitionService((prompt, document) -> rawDraft, validator, objectMapper,
                new AiProperties(), new StableStepIdNormalizer(), new TopologyFingerprint(), canonicalBuilder(), trackingFaultDraftBuilder,
                promptProvider, new AiTraceProperties());

        assertThatThrownBy(() -> service.recognize(sourceDocument()))
                .isInstanceOf(InvalidSemanticDraftException.class)
                .hasMessageContaining("未通过结构校验");
        assertThat(faultDraftBuilt).isFalse();
    }

    @Test
    void normalizerReplacesAiLocalIdsWithStableSourceLocationIds() {
        FaultSemanticDraft normalized = new StableStepIdNormalizer().normalize(validDraft(), "{}");

        assertThat(normalized.steps()).extracting(LogicalStep::id)
                .containsExactly("STEP-T0-R0-C0", "STEP-T0-R1-C0");
        assertThat(normalized.steps().get(0).aiLocalId()).isNull();
        assertThat(normalized.steps().get(0).branches().get(0).target().stepId())
                .isEqualTo("STEP-T0-R1-C0");
    }

    @Test
    void recognitionServiceKeepsModelResponseAndAppendsTopologyWarnings() throws Exception {
        FaultSemanticDraft draft = validDraft();
        String rawDraft = objectMapper.writeValueAsString(draft);
        AiModelClient modelClient = (systemPrompt, document) -> rawDraft;
        AiProperties properties = new AiProperties();
        properties.getText().setInputMode("structured");
        AiSemanticRecognitionService service = new AiSemanticRecognitionService(modelClient, validator, objectMapper, properties,
                new StableStepIdNormalizer(), new TopologyFingerprint(), canonicalBuilder(), faultDraftBuilder(), promptProvider, new AiTraceProperties());

        var response = service.recognize(sourceDocument());

        assertThat(response.draft().steps()).hasSize(2);
        assertThat(response.usedInputMode()).isEqualTo("structured");
        assertThat(response.rawModelResponse()).contains("LOCAL_001");
        assertThat(response.semanticTopologyFingerprint()).contains("STEP-T0-R0-C0");
        assertThat(response.canonicalStatus()).isEqualTo("READY");
    }

    @Test
    void invalidJsonDoesNotBecomeAFalseSuccess() {
        AiModelClient modelClient = (systemPrompt, document) -> "not-json";
        AiSemanticRecognitionService service = new AiSemanticRecognitionService(modelClient, validator, objectMapper, new AiProperties(),
                new StableStepIdNormalizer(), new TopologyFingerprint(), canonicalBuilder(), faultDraftBuilder(), promptProvider, new AiTraceProperties());

        assertThatThrownBy(() -> service.recognize(sourceDocument()))
                .isInstanceOf(InvalidSemanticDraftException.class)
                .hasMessageContaining("不是可用的");
    }

    @Test
    void blockingIssueCodeProducesReviewRequiredCanonicalFlowWithoutDiscardingSemanticDraft() throws Exception {
        FaultSemanticDraft draft = new FaultSemanticDraft(validDraft().documentSummary(), validDraft().steps(),
                List.of(new SemanticIssue("TRANSITION_ACTION_AMBIGUOUS", "warning", "分支的独立过渡动作未能可靠提取。")));
        String rawDraft = objectMapper.writeValueAsString(draft);
        AiSemanticRecognitionService service = new AiSemanticRecognitionService((prompt, document) -> rawDraft, validator, objectMapper,
                new AiProperties(), new StableStepIdNormalizer(), new TopologyFingerprint(), canonicalBuilder(), faultDraftBuilder(), promptProvider, new AiTraceProperties());

        var response = service.recognize(sourceDocument());

        assertThat(response.draft().steps()).isNotEmpty();
        assertThat(response.semanticStatus()).isEqualTo("REVIEW_REQUIRED");
        assertThat(response.canonicalStatus()).isEqualTo("REVIEW_REQUIRED");
        assertThat(response.canonicalFlow()).isNotNull();
        assertThat(response.draft().issues()).anyMatch(issue -> issue.code().equals("TRANSITION_ACTION_AMBIGUOUS") && issue.severity().equals("blocking"));
    }

    @Test
    void preservesBranchConditionAmbiguityCodeAsBlockingInsteadOfReclassifyingIt() {
        var issue = SemanticIssuePolicy.effective(new SemanticIssue("BRANCH_CONDITION_AMBIGUOUS", "blocking", "条件来自推断。"));

        assertThat(issue.code()).isEqualTo("BRANCH_CONDITION_AMBIGUOUS");
        assertThat(issue.severity()).isEqualTo("blocking");
    }

    @Test
    void doesNotDuplicateADeclaredUnresolvedTargetIssueForTheSameBranch() {
        Evidence evidence = new Evidence("t0-r0-c0", "检查电源");
        LogicalStep step = new LogicalStep("STEP-T0-R0-C0", null, null, null,
                new SemanticAction("检查电源", List.of(evidence)), new SemanticDecision("choice", "状态", null, List.of(evidence)),
                List.of(new SemanticBranch("待确认", null, new BranchTarget("unresolved", null, null, List.of("STEP-X")),
                        List.of(evidence), 0.5, List.of(new SemanticIssue("TARGET_STEP_UNRESOLVED", "blocking", "AI 已标记目标待确认。")))),
                List.of(), 0.5, List.of());

        var result = validator.validate(new FaultSemanticDraft(new DocumentSummary(null, null), List.of(step), List.of()), sourceDocument());

        assertThat(result.issueSummaries()).filteredOn(issue -> issue.code().equals("TARGET_STEP_UNRESOLVED")
                && "STEP-T0-R0-C0".equals(issue.stepId()) && Integer.valueOf(0).equals(issue.branchIndex())).hasSize(1);
    }

    @Test
    void promptDefinesEndAsTheCurrentSourceScopeBoundaryWithoutSampleSpecificWords() {
        assertThat(promptProvider.tablePrompt().system()).contains("当前源资料范围内的终止");
        assertThat(promptProvider.tablePrompt().system()).doesNotContain("检查配电柜供电");
    }

    private FaultSemanticDraft validDraft() {
        Evidence firstEvidence = new Evidence("t0-r0-c0", "检查电源");
        Evidence secondEvidence = new Evidence("t0-r1-c0", "完成检查");
        LogicalStep second = new LogicalStep(null, "LOCAL_002", "2", null,
                new SemanticAction("完成检查", List.of(secondEvidence)), new SemanticDecision("none", null, null, List.of()),
                List.of(new SemanticBranch("检查完成", null, new BranchTarget("end", null, "结束本次检查", List.of()), List.of(secondEvidence), 0.8, List.of())),
                List.of(), 0.8, List.of());
        LogicalStep first = new LogicalStep(null, "LOCAL_001", "1", new SemanticSubject("电源", List.of(firstEvidence)),
                new SemanticAction("检查电源", List.of(firstEvidence)), new SemanticDecision("yesNo", "是否供电？", null, List.of(firstEvidence)),
                List.of(
                        new SemanticBranch("供电正常", "yes", null, new BranchTarget("step", "LOCAL_002", null, List.of()), List.of(firstEvidence), 0.9, List.of()),
                        new SemanticBranch("供电异常", "no", null, new BranchTarget("end", null, "结束本次检查", List.of()), List.of(firstEvidence), 0.9, List.of())
                ),
                List.of(), 0.9, List.of());
        return new FaultSemanticDraft(new DocumentSummary(null, null), List.of(first, second), List.of());
    }

    private CanonicalFaultFlowBuilder canonicalBuilder() {
        return new CanonicalFaultFlowBuilder(validator, new CanonicalFaultFlowValidator());
    }

    private FaultIsolationDraftBuilder faultDraftBuilder() { return new FaultIsolationDraftBuilder(validator); }

    private ParsedDocumentResponse sourceDocument() {
        TableCell firstCell = new TableCell("t0-r0-c0", 0, 0, "检查电源", List.of("检查电源"), 1, 1, false, new RawMergeInfo(null, null, null));
        TableCell secondCell = new TableCell("t0-r1-c0", 1, 0, "完成检查", List.of("完成检查"), 1, 1, false, new RawMergeInfo(null, null, null));
        TableBlock table = new TableBlock("t-000", 0, 0, 2, 1, List.of(new TableRow(0, List.of(firstCell)), new TableRow(1, List.of(secondCell))));
        return new ParsedDocumentResponse("document-1", "sample.docx", 0, 1, List.<DocumentBlock>of(table));
    }
}
