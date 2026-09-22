package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiProperties;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.canonical.CanonicalFaultFlow;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.RecognitionResponse;
import com.faultai.dto.semantic.SemanticIssue;
import com.faultai.service.canonical.CanonicalBuildException;
import com.faultai.service.canonical.CanonicalFaultFlowBuilder;
import com.faultai.service.faultdraft.FaultIsolationDraftBuildException;
import com.faultai.service.faultdraft.FaultIsolationDraftBuilder;
import com.faultai.service.debug.DebugTrace;
import com.faultai.service.debug.DebugTraceContext;
import com.faultai.service.debug.RecognitionTimingCollector;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AiSemanticRecognitionService {
    private final AiModelClient aiModelClient;
    private final SemanticDraftValidator validator;
    private final ObjectMapper objectMapper;
    private final AiProperties properties;
    private final StableStepIdNormalizer stableStepIdNormalizer;
    private final TopologyFingerprint topologyFingerprint;
    private final CanonicalFaultFlowBuilder canonicalFaultFlowBuilder;
    private final FaultIsolationDraftBuilder faultIsolationDraftBuilder;
    private final PromptProvider promptProvider;

    public AiSemanticRecognitionService(
            AiModelClient aiModelClient,
            SemanticDraftValidator validator,
            ObjectMapper objectMapper,
            AiProperties properties,
            StableStepIdNormalizer stableStepIdNormalizer,
            TopologyFingerprint topologyFingerprint,
            CanonicalFaultFlowBuilder canonicalFaultFlowBuilder,
            FaultIsolationDraftBuilder faultIsolationDraftBuilder,
            PromptProvider promptProvider
    ) {
        this.aiModelClient = aiModelClient;
        this.validator = validator;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.stableStepIdNormalizer = stableStepIdNormalizer;
        this.topologyFingerprint = topologyFingerprint;
        this.canonicalFaultFlowBuilder = canonicalFaultFlowBuilder;
        this.faultIsolationDraftBuilder = faultIsolationDraftBuilder;
        this.promptProvider = promptProvider;
    }

    public RecognitionResponse recognize(ParsedDocumentResponse document) {
        long inputPreparationStartedAt = System.nanoTime();
        DebugTrace trace = DebugTrace.start(document);
        RecognitionTimingCollector timing = new RecognitionTimingCollector(trace.requestId(), trace);
        DebugTraceContext.set(trace);
        DebugTraceContext.setTiming(timing);
        trace.stage(1, "WORD_PARSE");
        trace.line("fileName=" + document.fileName() + "\nfileSize=" + document.fileSize() + "\nblocks=" + document.blocks().size() + "\ntables=" + document.tableCount());
        trace.json("Word Parse Result", document, objectMapper);
        timing.inputPreparation((System.nanoTime() - inputPreparationStartedAt) / 1_000_000);
        String rawResponse = null;
        try {
            rawResponse = aiModelClient.recognize(promptProvider.tablePrompt(), document);
            trace.stage(4, "RAW_AI_RESPONSE");
            trace.line("rawModelResponse:\n" + rawResponse);
            trace.stage(5, "JSON_PARSE_SCHEMA_VALIDATION");
            trace.line("raw JSON valid=true");
            long responseParseStartedAt = System.nanoTime();
            FaultSemanticDraft beforeNormalize = objectMapper.readValue(rawResponse, FaultSemanticDraft.class);
            timing.aiResponseParse((System.nanoTime() - responseParseStartedAt) / 1_000_000);
            trace.line("DTO deserialization=true\nSchema validation=provider structured-output constraint accepted; local structural validation follows.");
            trace.stage(6, "SEMANTIC_DRAFT_BEFORE_STABLE_ID_NORMALIZE");
            trace.json("Semantic Draft Before Stable-ID Normalize", beforeNormalize, objectMapper);
            long stableIdStartedAt = System.nanoTime();
            FaultSemanticDraft draft = stableStepIdNormalizer.normalize(beforeNormalize, rawResponse);
            timing.semanticStableId((System.nanoTime() - stableIdStartedAt) / 1_000_000);
            long validationStartedAt = System.nanoTime();
            SemanticDraftValidator.ValidationResult validation = validator.validate(draft, document);
            timing.semanticValidation((System.nanoTime() - validationStartedAt) / 1_000_000);
            if (validation.hasErrors()) {
                trace.stage(8, "SEMANTIC_VALIDATOR");
                trace.line("structuralErrors:\n" + String.join("\n", validation.errors()));
                throw new InvalidSemanticDraftException("AI 返回结果未通过结构校验。", rawResponse, validation.errors(), null);
            }
            draft = withTopologyIssues(draft, validation.topologyIssues());
            trace.stage(9, "SEMANTIC_GATE_DECISION");
            trace.json("Semantic Issue Summaries", validation.issueSummaries(), objectMapper);
            String requestedMode = properties.getText().getInputMode() == null ? "structured" : properties.getText().getInputMode().trim().toLowerCase();
            String note = "hybrid".equals(requestedMode)
                    ? "当前客户端未启用原始 Word 文件传输，已回退为 structured。"
                    : "结构化解析 JSON 作为主输入。";
            CanonicalFaultFlow canonicalFlow = null;
            String semanticStatus = validation.hasBlockingIssues() ? "REVIEW_REQUIRED" : "READY";
            String canonicalStatus = "FAILED";
            List<String> canonicalIssues = List.of();
            FaultIsolationDraft faultIsolationDraft = null;
            String faultIsolationDraftStatus = "FAILED";
            List<String> faultIsolationDraftIssues = List.of();
            if (validation.hasBlockingIssues()) {
                trace.line("SEMANTIC_GATE = REVIEW_REQUIRED");
                validation.issueSummaries().stream().filter(item -> "blocking".equals(item.severity()))
                        .forEach(item -> trace.line("REVIEW_REQUIRED code=" + item.code() + " stepId=" + item.stepId() + " branchIndex=" + item.branchIndex() + " message=" + item.message()));
            } else {
                trace.line("SEMANTIC_GATE = READY");
            }
            trace.line("SEMANTIC_RESULT_STATUS=" + semanticStatus + " reviewIssueCount=" + validation.issueSummaries().stream().filter(item -> "blocking".equals(item.severity())).count() + " fatalIssueCount=" + validation.errors().size());
            trace.stage(10, "FAULT_ISOLATION_DRAFT_BUILD");
            try {
                long faultDraftBuildStartedAt = System.nanoTime();
                faultIsolationDraft = faultIsolationDraftBuilder.build(draft, document);
                timing.faultDraftBuild((System.nanoTime() - faultDraftBuildStartedAt) / 1_000_000);
                faultIsolationDraftStatus = faultIsolationDraft.status();
                trace.json("Fault Isolation Draft Builder Output", faultIsolationDraft, objectMapper);
                trace.line("FAULT_ISOLATION_DRAFT_STATUS=" + faultIsolationDraftStatus + " reviewIssueCount="
                        + faultIsolationDraft.reviewIssues().size() + " fingerprint=" + faultIsolationDraft.fingerprint());
            } catch (FaultIsolationDraftBuildException exception) {
                faultIsolationDraftIssues = exception.getIssues();
                trace.line("FAULT_ISOLATION_DRAFT_STATUS=FAILED\n" + String.join("\n", faultIsolationDraftIssues));
            }
            trace.stage(11, "CANONICAL_BUILD");
            trace.line("Canonical Build START\ninputSemanticFingerprint=" + topologyFingerprint.create(draft));
            try {
                long canonicalBuildStartedAt = System.nanoTime();
                canonicalFlow = canonicalFaultFlowBuilder.build(draft, document);
                timing.canonicalBuild((System.nanoTime() - canonicalBuildStartedAt) / 1_000_000);
                canonicalStatus = canonicalFlow.status();
                trace.json("Canonical Builder Output", canonicalFlow, objectMapper);
                canonicalFlow.steps().stream().filter(step -> step.derived()).forEach(step -> trace.line(
                        "DERIVED_STEP sourceBranch=" + step.derivation().sourceBranchId() + " baseTargetStep=" + step.derivation().baseStepId()
                                + " transitionAction=" + step.derivation().transitionAction() + " derivedStepId=" + step.id() + " derivedAction=" + step.action().text()));
                canonicalFlow.ends().forEach(end -> trace.line("CANONICAL_END id=" + end.id() + " action=" + end.actionText()));
                trace.line("CANONICAL_STATUS=" + canonicalStatus + " reviewIssueCount=" + canonicalFlow.reviewIssues().size() + " fatalIssueCount=0\ncanonicalFingerprint=" + canonicalFlow.fingerprint() + "\nCanonical Validator=PASS");
            } catch (CanonicalBuildException exception) {
                canonicalIssues = exception.getIssues();
                trace.line("CANONICAL_STATUS=FAILED reviewIssueCount=" + validation.issueSummaries().stream().filter(item -> "blocking".equals(item.severity())).count() + " fatalIssueCount=" + canonicalIssues.size() + "\nCanonical Build FAILED\n" + String.join("\n", canonicalIssues));
            }
            long responseBuildStartedAt = System.nanoTime();
            new RecognitionResponse(draft, "structured", note, rawResponse, topologyFingerprint.create(draft), semanticStatus,
                    faultIsolationDraft, faultIsolationDraftStatus, faultIsolationDraftIssues, canonicalFlow, canonicalStatus, canonicalIssues,
                    validation.issueSummaries(), trace.requestId(), trace.fileName(), null);
            timing.responseBuild((System.nanoTime() - responseBuildStartedAt) / 1_000_000);
            return new RecognitionResponse(draft, "structured", note, rawResponse, topologyFingerprint.create(draft), semanticStatus,
                    faultIsolationDraft, faultIsolationDraftStatus, faultIsolationDraftIssues, canonicalFlow, canonicalStatus, canonicalIssues,
                    validation.issueSummaries(), trace.requestId(), trace.fileName(), timing.snapshot());
        } catch (InvalidSemanticDraftException exception) {
            trace.line("SEMANTIC_RESULT_STATUS=FAILED reviewIssueCount=0 fatalIssueCount=" + exception.getIssues().size() + "\nRecognition failed: " + exception.getMessage());
            throw exception;
        } catch (Exception exception) {
            trace.stage(5, "JSON_PARSE_SCHEMA_VALIDATION");
            trace.line("SEMANTIC_RESULT_STATUS=FAILED reviewIssueCount=0 fatalIssueCount=1\nraw JSON valid=false\nexception=" + exception.getClass().getSimpleName() + "\nmessage=" + exception.getMessage());
            throw new InvalidSemanticDraftException("AI 返回的内容不是可用的 Fault Semantic Draft JSON。", rawResponse,
                    List.of("无法将模型输出解析为预期 JSON。"), exception);
        } finally {
            DebugTraceContext.clear();
            trace.close();
        }
    }

    private FaultSemanticDraft withTopologyIssues(FaultSemanticDraft draft, List<SemanticIssue> topologyIssues) {
        if (topologyIssues.isEmpty()) return draft;
        List<SemanticIssue> issues = new java.util.ArrayList<>();
        if (draft.issues() != null) issues.addAll(draft.issues());
        issues.addAll(topologyIssues);
        return new FaultSemanticDraft(draft.documentSummary(), draft.steps(), List.copyOf(issues));
    }
}
