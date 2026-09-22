package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiProperties;
import com.faultai.config.AiTraceProperties;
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
import com.faultai.service.debug.AiTraceContext;
import com.faultai.service.debug.AiTraceRecord;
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
    private final AiTraceProperties traceProperties;

    public AiSemanticRecognitionService(
            AiModelClient aiModelClient,
            SemanticDraftValidator validator,
            ObjectMapper objectMapper,
            AiProperties properties,
            StableStepIdNormalizer stableStepIdNormalizer,
            TopologyFingerprint topologyFingerprint,
            CanonicalFaultFlowBuilder canonicalFaultFlowBuilder,
            FaultIsolationDraftBuilder faultIsolationDraftBuilder,
            PromptProvider promptProvider,
            AiTraceProperties traceProperties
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
        this.traceProperties = traceProperties;
    }

    public RecognitionResponse recognize(ParsedDocumentResponse document) {
        long inputPreparationStartedAt = System.nanoTime();
        DebugTrace trace = DebugTrace.start(document);
        RecognitionTimingCollector timing = new RecognitionTimingCollector(trace.requestId(), trace);
        AiTraceRecord aiTrace = new AiTraceRecord(traceProperties.isEnabled(), traceProperties.isRawEnabled(), trace.requestId(), "WORD", document.fileName());
        DebugTraceContext.set(trace);
        DebugTraceContext.setTiming(timing);
        AiTraceContext.set(aiTrace);
        trace.stage(1, "WORD_PARSE");
        trace.line("fileName=" + document.fileName() + "\nfileSize=" + document.fileSize() + "\nblocks=" + document.blocks().size() + "\ntables=" + document.tableCount());
        trace.json("Word Parse Result", document, objectMapper);
        timing.inputPreparation((System.nanoTime() - inputPreparationStartedAt) / 1_000_000);
        String rawResponse = null;
        try {
            rawResponse = aiModelClient.recognize(promptProvider.tablePrompt(), document);
            trace.stage(4, "RAW_AI_RESPONSE");
            if (aiTrace.rawEnabled()) trace.line("rawModelResponse:\n" + rawResponse);
            else trace.line("rawModelResponse omitted because AI_TRACE_RAW_ENABLED=false.");
            trace.stage(5, "JSON_PARSE_SCHEMA_VALIDATION");
            long responseParseStartedAt = System.nanoTime();
            FaultSemanticDraft beforeNormalize;
            try {
                beforeNormalize = objectMapper.readValue(rawResponse, FaultSemanticDraft.class);
                long responseParseMs = (System.nanoTime() - responseParseStartedAt) / 1_000_000;
                timing.aiResponseParse(responseParseMs);
                aiTrace.responseJsonParse(true, responseParseMs);
                aiTrace.inspectWordIds(objectMapper.readTree(rawResponse));
                trace.line("raw JSON valid=true");
            } catch (Exception exception) {
                long responseParseMs = (System.nanoTime() - responseParseStartedAt) / 1_000_000;
                aiTrace.responseJsonParse(false, responseParseMs);
                aiTrace.fail("JSON_PARSE", exception);
                throw exception;
            }
            trace.line("DTO deserialization=true\nSchema validation=provider structured-output constraint accepted; local structural validation follows.");
            trace.stage(6, "SEMANTIC_DRAFT_BEFORE_STABLE_ID_NORMALIZE");
            trace.json("Semantic Draft Before Stable-ID Normalize", beforeNormalize, objectMapper);
            long stableIdStartedAt = System.nanoTime();
            FaultSemanticDraft draft;
            try {
                draft = stableStepIdNormalizer.normalize(beforeNormalize, rawResponse);
                long semanticDraftBuildMs = (System.nanoTime() - stableIdStartedAt) / 1_000_000;
                timing.semanticStableId(semanticDraftBuildMs);
                aiTrace.semanticDraftBuild(true, semanticDraftBuildMs);
            } catch (InvalidSemanticDraftException exception) {
                long semanticDraftBuildMs = (System.nanoTime() - stableIdStartedAt) / 1_000_000;
                aiTrace.semanticDraftBuild(false, semanticDraftBuildMs);
                aiTrace.fail("ID_VALIDATION", exception);
                throw exception;
            }
            long validationStartedAt = System.nanoTime();
            SemanticDraftValidator.ValidationResult validation = validator.validate(draft, document);
            long validationMs = (System.nanoTime() - validationStartedAt) / 1_000_000;
            timing.semanticValidation(validationMs);
            aiTrace.validation(!validation.hasErrors(), validationMs);
            if (validation.hasErrors()) {
                trace.stage(8, "SEMANTIC_VALIDATOR");
                trace.line("structuralErrors:\n" + String.join("\n", validation.errors()));
                InvalidSemanticDraftException exception = new InvalidSemanticDraftException("AI 返回结果未通过结构校验。", rawResponse, validation.errors(), null);
                aiTrace.fail("BUSINESS_VALIDATION", exception);
                throw exception;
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
            recordFinalResult(aiTrace, draft, semanticStatus, validation.issueSummaries());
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
            aiTrace.fail("SEMANTIC_BUILD", exception);
            trace.line("SEMANTIC_RESULT_STATUS=FAILED reviewIssueCount=0 fatalIssueCount=" + exception.getIssues().size() + "\nRecognition failed: " + exception.getMessage());
            throw exception;
        } catch (Exception exception) {
            aiTrace.fail("UNKNOWN", exception);
            trace.stage(5, "JSON_PARSE_SCHEMA_VALIDATION");
            trace.line("SEMANTIC_RESULT_STATUS=FAILED reviewIssueCount=0 fatalIssueCount=1\nraw JSON valid=false\nexception=" + exception.getClass().getSimpleName() + "\nmessage=" + exception.getMessage());
            throw new InvalidSemanticDraftException("AI 返回的内容不是可用的 Fault Semantic Draft JSON。", rawResponse,
                    List.of("无法将模型输出解析为预期 JSON。"), exception);
        } finally {
            aiTrace.emit(trace, objectMapper);
            AiTraceContext.clear();
            DebugTraceContext.clear();
            trace.close();
        }
    }

    private void recordFinalResult(AiTraceRecord aiTrace, FaultSemanticDraft draft, String status, List<com.faultai.dto.semantic.SemanticIssueSummary> issues) {
        int actionCount = draft.steps().stream().mapToInt(step -> step != null && step.action() != null ? 1 : 0).sum();
        int questionCount = draft.steps().stream().mapToInt(step -> step != null && step.decision() != null && org.springframework.util.StringUtils.hasText(step.decision().question()) ? 1 : 0).sum();
        int branchCount = draft.steps().stream().mapToInt(step -> step == null || step.branches() == null ? 0 : step.branches().size()).sum();
        int endCount = draft.steps().stream().flatMap(step -> step == null || step.branches() == null ? java.util.stream.Stream.empty() : step.branches().stream())
                .mapToInt(branch -> branch != null && branch.target() != null && "end".equals(branch.target().type()) ? 1 : 0).sum();
        java.util.Map<String, Integer> reviewTypes = new java.util.LinkedHashMap<>();
        issues.forEach(issue -> reviewTypes.merge(issue.code(), 1, Integer::sum));
        aiTrace.finalResult(status, actionCount, questionCount, endCount, branchCount, reviewTypes);
    }

    private FaultSemanticDraft withTopologyIssues(FaultSemanticDraft draft, List<SemanticIssue> topologyIssues) {
        if (topologyIssues.isEmpty()) return draft;
        List<SemanticIssue> issues = new java.util.ArrayList<>();
        if (draft.issues() != null) issues.addAll(draft.issues());
        issues.addAll(topologyIssues);
        return new FaultSemanticDraft(draft.documentSummary(), draft.steps(), List.copyOf(issues));
    }
}
