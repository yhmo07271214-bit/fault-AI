package com.faultai.service.debug;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.semantic.FaultSemanticAiInput;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiTraceRecordTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void capturesComparableRequestProviderUsageAndIdDiagnostics() throws Exception {
        AiTraceRecord trace = new AiTraceRecord(true, true, "request-1", "WORD", "06.docx");
        trace.semanticMode("minimal");
        trace.requestContext("qwen3.8-max", "medium", null, "PT300S", "semantic-draft-v2.5");
        trace.requestPayload("system", "user {\"steps\":[]}", "{\"steps\":[]}", "{\"type\":\"object\"}");
        trace.providerStarted();
        trace.providerCompleted(200, "{\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":4,\"total_tokens\":14,\"completion_tokens_details\":{\"reasoning_tokens\":3}}}");
        trace.tokenUsage(mapper.readTree("{\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":4,\"total_tokens\":14,\"completion_tokens_details\":{\"reasoning_tokens\":3}}}"));
        trace.rawModelResponse("{\"steps\":[{\"aiLocalId\":\"A\",\"branches\":[{\"target\":{\"type\":\"step\",\"stepId\":\"B\"}}]},{\"aiLocalId\":\"A\"},{\"aiLocalId\":\" bad id \"},{}]}");
        trace.inspectWordIds(mapper.readTree("{\"steps\":[{\"aiLocalId\":\"A\",\"branches\":[{\"target\":{\"type\":\"step\",\"stepId\":\"B\"}}]},{\"aiLocalId\":\"A\"},{\"aiLocalId\":\" bad id \"},{}]}"));

        assertThat(trace.summary()).containsEntry("inputTokens", 10L).containsEntry("outputTokens", 4L).containsEntry("reasoningTokens", 3L).containsEntry("totalTokens", 14L);
        assertThat(trace.summary()).containsEntry("semanticMode", "minimal");
        assertThat(trace.tokenUsageLine()).contains("AI_INPUT_TOKENS=10", "AI_OUTPUT_TOKENS=4", "AI_REASONING_TOKENS=3", "AI_TOTAL_TOKENS=14");
        assertThat(trace.summary()).containsEntry("duplicateIdCount", 1).containsEntry("invalidIdCount", 1).containsEntry("missingIdCount", 1).containsEntry("brokenReferenceCount", 1);
        assertThat(trace.summary().get("providerRequestFingerprint")).isInstanceOf(String.class).asString().hasSize(64);
        assertThat(trace.summary()).containsEntry("temperatureSource", "PROVIDER_DEFAULT");
        assertThat(trace.detail().get("brokenReferences")).isInstanceOf(java.util.List.class);
    }

    @Test
    void recordsProviderFailureWithoutMaskingItsStage() {
        AiTraceRecord trace = new AiTraceRecord(true, true, "request-2", "WORD", "06.docx");
        trace.providerStarted();
        trace.providerFailed(new IllegalStateException("timeout"));

        assertThat(trace.summary()).containsEntry("providerRequestSuccess", false).containsEntry("errorStage", "PROVIDER_CALL").containsEntry("finalStatus", "FAILED");
    }

    @Test
    void fingerprintsStableAiInputWithoutSendingLocalDocumentId() throws Exception {
        ParsedDocumentResponse first = new ParsedDocumentResponse("local-a", "same.docx", 12, 0, java.util.List.of());
        ParsedDocumentResponse second = new ParsedDocumentResponse("local-b", "same.docx", 12, 0, java.util.List.of());
        String firstInput = mapper.writeValueAsString(FaultSemanticAiInput.from(first));
        String secondInput = mapper.writeValueAsString(FaultSemanticAiInput.from(second));
        AiTraceRecord firstTrace = new AiTraceRecord(true, true, "request-a", "WORD", "same.docx");
        AiTraceRecord secondTrace = new AiTraceRecord(true, true, "request-b", "WORD", "same.docx");
        firstTrace.localDocument(first.documentId()); secondTrace.localDocument(second.documentId());
        firstTrace.requestContext("qwen3.8-max", "medium", null, "PT300S", "semantic-draft-v2.5");
        secondTrace.requestContext("qwen3.8-max", "medium", null, "PT300S", "semantic-draft-v2.5");
        firstTrace.requestPayload("system", "user " + firstInput, firstInput, "schema");
        secondTrace.requestPayload("system", "user " + secondInput, secondInput, "schema");

        assertThat(firstInput).isEqualTo(secondInput).doesNotContain("documentId", "local-a", "local-b");
        assertThat(firstTrace.summary()).containsEntry("localDocumentId", "local-a").containsEntry("localDocumentIdSentToAi", false);
        assertThat(firstTrace.summary().get("semanticInputFingerprint")).isEqualTo(secondTrace.summary().get("semanticInputFingerprint"));
        assertThat(firstTrace.summary().get("providerRequestFingerprint")).isEqualTo(secondTrace.summary().get("providerRequestFingerprint"));
    }

    @Test
    void recordsEmptySemanticStepsAndUnknownIssueCodesWithoutChangingTheirMeaning() {
        AiTraceRecord trace = new AiTraceRecord(true, true, "request-3", "WORD", "04.docx");
        trace.semanticStepsEmpty(true);
        trace.unknownSemanticIssueCode("BRANCH_TRANSITION_PHRASE_ONLY", "warning", "仅包含过渡语句", "LOCAL_04", 1);
        trace.unknownSemanticIssueCode("EMPTY_STATE_COLUMNS_UNUSED", "info", "状态列未使用", null, null);

        assertThat(trace.summary()).containsEntry("semanticStepsEmpty", true)
                .containsEntry("unknownSemanticIssueCodeCount", 2)
                .containsEntry("unknownSemanticIssueCodes", Map.of("BRANCH_TRANSITION_PHRASE_ONLY", 1, "EMPTY_STATE_COLUMNS_UNUSED", 1));
    }
}
