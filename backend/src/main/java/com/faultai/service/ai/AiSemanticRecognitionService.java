package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiProperties;
import com.faultai.config.AiTraceProperties;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.canonical.CanonicalFaultFlow;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.faultdraft.FaultDraftReviewIssue;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.RecognitionResponse;
import com.faultai.dto.semantic.SemanticIssue;
import com.faultai.dto.semantic.ai.FaultSemanticAiDraft;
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
    private final SemanticDraftExpander semanticDraftExpander = new SemanticDraftExpander();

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
        aiTrace.localDocument(document.documentId());
        DebugTraceContext.set(trace);
        DebugTraceContext.setTiming(timing);
        AiTraceContext.set(aiTrace);
        trace.stage(1, "WORD_PARSE");
        trace.line("fileName=" + document.fileName() + "\nfileSize=" + document.fileSize() + "\nblocks=" + document.blocks().size() + "\ntables=" + document.tableCount());
        trace.json("Word Parse Result", document, objectMapper);
        timing.inputPreparation((System.nanoTime() - inputPreparationStartedAt) / 1_000_000);
        String rawResponse = null;
        boolean minimalMode = properties.getSemanticMode() == AiProperties.SemanticMode.MINIMAL;
        aiTrace.semanticMode(minimalMode ? "minimal" : "legacy");
        trace.line("SEMANTIC_MODE=" + (minimalMode ? "minimal" : "legacy"));
        try {
            rawResponse = minimalMode
                    ? aiModelClient.recognizeMinimal(promptProvider.minimalTablePrompt(), document)
                    : aiModelClient.recognize(promptProvider.tablePrompt(), document);
            trace.stage(4, "RAW_AI_RESPONSE");
            if (aiTrace.rawEnabled()) trace.line((minimalMode ? "MINIMAL_AI_RESPONSE:\n" : "rawModelResponse:\n") + rawResponse);
            else trace.line("rawModelResponse omitted because AI_TRACE_RAW_ENABLED=false.");
            trace.stage(5, "JSON_PARSE_SCHEMA_VALIDATION");
            long responseParseStartedAt = System.nanoTime();
            FaultSemanticDraft beforeNormalize;
            Object parsedResponse;
            try {
                parsedResponse = minimalMode
                        ? objectMapper.readValue(rawResponse, FaultSemanticAiDraft.class)
                        : objectMapper.readValue(rawResponse, FaultSemanticDraft.class);
                long responseParseMs = (System.nanoTime() - responseParseStartedAt) / 1_000_000;
                timing.aiResponseParse(responseParseMs);
                aiTrace.responseJsonParse(true, responseParseMs);
                if (minimalMode) {
                    FaultSemanticAiDraft minimalDraft = (FaultSemanticAiDraft) parsedResponse;
                    aiTrace.semanticStepsEmpty(minimalDraft.steps() == null || minimalDraft.steps().isEmpty());
                } else {
                    FaultSemanticDraft legacyDraft = (FaultSemanticDraft) parsedResponse;
                    aiTrace.inspectWordIds(objectMapper.readTree(rawResponse));
                    aiTrace.semanticStepsEmpty(legacyDraft.steps() == null || legacyDraft.steps().isEmpty());
                    traceUnknownSemanticIssueCodes(aiTrace, legacyDraft);
                }
                trace.line("raw JSON valid=true");
            } catch (Exception exception) {
                long responseParseMs = (System.nanoTime() - responseParseStartedAt) / 1_000_000;
                aiTrace.responseJsonParse(false, responseParseMs);
                aiTrace.fail("JSON_PARSE", exception);
                throw exception;
            }
            trace.line("DTO deserialization=true\nSchema validation=provider structured-output constraint accepted; local structural validation follows.");
            if (minimalMode) {
                long expandStartedAt = System.nanoTime();
                try {
                    beforeNormalize = semanticDraftExpander.expand((FaultSemanticAiDraft) parsedResponse, document);
                } finally {
                    timing.semanticExpand((System.nanoTime() - expandStartedAt) / 1_000_000);
                }
                trace.stage(6, "SEMANTIC_EXPAND");
                trace.json("SEMANTIC_EXPANDED_DRAFT", beforeNormalize, objectMapper);
            } else {
                beforeNormalize = (FaultSemanticDraft) parsedResponse;
                trace.stage(6, "SEMANTIC_DRAFT_BEFORE_STABLE_ID_NORMALIZE");
                trace.json("Semantic Draft Before Stable-ID Normalize", beforeNormalize, objectMapper);
            }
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
                aiTrace.fail(hasEmptySteps(draft) ? "SEMANTIC_VALIDATION" : "BUSINESS_VALIDATION", exception);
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
            recordFinalResult(aiTrace, draft, semanticStatus, validation.issueSummaries(), faultIsolationDraft,
                    faultIsolationDraftStatus, canonicalFlow, canonicalStatus);
            long responseBuildStartedAt = System.nanoTime();
            new RecognitionResponse(draft, "structured", note, rawResponse, topologyFingerprint.create(draft), semanticStatus,
                    faultIsolationDraft, faultIsolationDraftStatus, faultIsolationDraftIssues, canonicalFlow, canonicalStatus, canonicalIssues,
                    validation.issueSummaries(), trace.requestId(), trace.fileName(), null);
            timing.responseBuild((System.nanoTime() - responseBuildStartedAt) / 1_000_000);
            return new RecognitionResponse(draft, "structured", note, rawResponse, topologyFingerprint.create(draft), semanticStatus,
                    faultIsolationDraft, faultIsolationDraftStatus, faultIsolationDraftIssues, canonicalFlow, canonicalStatus, canonicalIssues,
                    validation.issueSummaries(), trace.requestId(), trace.fileName(), timing.snapshot());
        } catch (InvalidSemanticAiDraftException exception) {
            aiTrace.fail("SEMANTIC_EXPAND", exception);
            trace.line("SEMANTIC_RESULT_STATUS=FAILED\nSEMANTIC_EXPAND failed: " + String.join("\n", exception.errors()));
            throw new InvalidSemanticDraftException("AI 最小语义结果无法展开。", rawResponse, exception.errors(), exception);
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

    private void recordFinalResult(AiTraceRecord aiTrace, FaultSemanticDraft draft, String semanticStatus,
            List<com.faultai.dto.semantic.SemanticIssueSummary> semanticIssues, FaultIsolationDraft faultDraft,
            String faultDraftStatus, CanonicalFaultFlow canonicalFlow, String canonicalStatus) {
        int actionCount = draft.steps().stream().mapToInt(step -> step != null && step.action() != null ? 1 : 0).sum();
        int questionCount = draft.steps().stream().mapToInt(step -> step != null && step.decision() != null && org.springframework.util.StringUtils.hasText(step.decision().question()) ? 1 : 0).sum();
        int branchCount = draft.steps().stream().mapToInt(step -> step == null || step.branches() == null ? 0 : step.branches().size()).sum();
        int endCount = draft.steps().stream().flatMap(step -> step == null || step.branches() == null ? java.util.stream.Stream.empty() : step.branches().stream())
                .mapToInt(branch -> branch != null && branch.target() != null && "end".equals(branch.target().type()) ? 1 : 0).sum();
        int yesNoDecisionCount = (int) draft.steps().stream().filter(step -> step != null && step.decision() != null && "yesNo".equals(step.decision().type())).count();
        int choiceDecisionCount = (int) draft.steps().stream().filter(step -> step != null && step.decision() != null && "choice".equals(step.decision().type())).count();
        int noneDecisionCount = (int) draft.steps().stream().filter(step -> step != null && (step.decision() == null || "none".equals(step.decision().type()))).count();
        java.util.Map<String, Integer> blockingIssueTypes = issueTypes(semanticIssues.stream().filter(issue -> "blocking".equals(issue.severity())).toList());
        java.util.Map<String, Integer> faultDraftReviewTypes = faultDraft == null ? java.util.Map.of()
                : faultDraft.reviewIssues().stream().collect(java.util.stream.Collectors.toMap(FaultDraftReviewIssue::code, issue -> 1, Integer::sum, java.util.LinkedHashMap::new));
        String finalStatus = semanticStatus;
        String finalStatusSource = "SEMANTIC_GATE";
        if (!"READY".equals(semanticStatus)) {
            finalStatus = semanticStatus;
        } else if (!"READY".equals(faultDraftStatus)) {
            finalStatus = faultDraftStatus;
            finalStatusSource = "FAULT_DRAFT";
        } else {
            finalStatus = canonicalStatus;
            finalStatusSource = "CANONICAL";
        }
        aiTrace.wordResult(finalStatus, finalStatusSource, actionCount, questionCount, endCount, branchCount,
                draft.steps().size(), branchCount, yesNoDecisionCount, choiceDecisionCount, noneDecisionCount,
                semanticIssues.size(), (int) semanticIssues.stream().filter(issue -> "blocking".equals(issue.severity())).count(),
                (int) semanticIssues.stream().filter(issue -> "warning".equals(issue.severity())).count(),
                (int) semanticIssues.stream().filter(issue -> "info".equals(issue.severity())).count(), blockingIssueTypes,
                faultDraft == null ? 0 : faultDraft.reviewIssues().size(), faultDraftReviewTypes,
                canonicalFlow == null ? 0 : canonicalFlow.reviewIssues().size());
    }

    private java.util.Map<String, Integer> issueTypes(List<com.faultai.dto.semantic.SemanticIssueSummary> issues) {
        java.util.Map<String, Integer> types = new java.util.LinkedHashMap<>();
        issues.forEach(issue -> types.merge(issue.code(), 1, Integer::sum));
        return types;
    }

    private boolean hasEmptySteps(FaultSemanticDraft draft) {
        return draft == null || draft.steps() == null || draft.steps().isEmpty();
    }

    private void traceUnknownSemanticIssueCodes(AiTraceRecord aiTrace, FaultSemanticDraft draft) {
        inspectUnknownIssues(aiTrace, draft.issues(), null, null);
        if (draft.steps() == null) return;
        for (LogicalStep step : draft.steps()) {
            if (step == null) continue;
            inspectUnknownIssues(aiTrace, step.issues(), step.aiLocalId(), null);
            if (step.branches() == null) continue;
            for (int index = 0; index < step.branches().size(); index++) {
                var branch = step.branches().get(index);
                if (branch != null) inspectUnknownIssues(aiTrace, branch.issues(), step.aiLocalId(), index);
            }
        }
    }

    private void inspectUnknownIssues(AiTraceRecord aiTrace, List<com.faultai.dto.semantic.SemanticIssue> issues,
            String stepAiLocalId, Integer branchIndex) {
        if (issues == null) return;
        for (com.faultai.dto.semantic.SemanticIssue issue : issues) {
            if (issue != null && !SemanticIssuePolicy.isSupportedCode(issue.code())) {
                aiTrace.unknownSemanticIssueCode(issue.code(), issue.severity(), issue.message(), stepAiLocalId, branchIndex);
            }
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
