package com.faultai.service.debug;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiTraceRecordTests {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void capturesComparableRequestProviderUsageAndIdDiagnostics() throws Exception {
        AiTraceRecord trace = new AiTraceRecord(true, true, "request-1", "WORD", "06.docx");
        trace.requestContext("qwen3.8-max", "medium", null, "PT300S", "semantic-draft-v2.5");
        trace.requestPayload("system", "user {\"steps\":[]}", "{\"steps\":[]}", "{\"type\":\"object\"}");
        trace.providerStarted();
        trace.providerCompleted(200, "{\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":4,\"total_tokens\":14,\"completion_tokens_details\":{\"reasoning_tokens\":3}}}");
        trace.tokenUsage(mapper.readTree("{\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":4,\"total_tokens\":14,\"completion_tokens_details\":{\"reasoning_tokens\":3}}}"));
        trace.rawModelResponse("{\"steps\":[{\"aiLocalId\":\"A\",\"branches\":[{\"target\":{\"type\":\"step\",\"stepId\":\"B\"}}]},{\"aiLocalId\":\"A\"},{\"aiLocalId\":\" bad id \"},{}]}");
        trace.inspectWordIds(mapper.readTree("{\"steps\":[{\"aiLocalId\":\"A\",\"branches\":[{\"target\":{\"type\":\"step\",\"stepId\":\"B\"}}]},{\"aiLocalId\":\"A\"},{\"aiLocalId\":\" bad id \"},{}]}"));

        assertThat(trace.summary()).containsEntry("inputTokens", 10L).containsEntry("outputTokens", 4L).containsEntry("reasoningTokens", 3L).containsEntry("totalTokens", 14L);
        assertThat(trace.summary()).containsEntry("duplicateIdCount", 1).containsEntry("invalidIdCount", 1).containsEntry("missingIdCount", 1).containsEntry("brokenReferenceCount", 1);
        assertThat(trace.summary().get("requestFingerprint")).isInstanceOf(String.class).asString().hasSize(64);
        assertThat(trace.detail().get("brokenReferences")).isInstanceOf(java.util.List.class);
    }

    @Test
    void recordsProviderFailureWithoutMaskingItsStage() {
        AiTraceRecord trace = new AiTraceRecord(true, true, "request-2", "WORD", "06.docx");
        trace.providerStarted();
        trace.providerFailed(new IllegalStateException("timeout"));

        assertThat(trace.summary()).containsEntry("providerRequestSuccess", false).containsEntry("errorStage", "PROVIDER_CALL").containsEntry("finalStatus", "FAILED");
    }
}
