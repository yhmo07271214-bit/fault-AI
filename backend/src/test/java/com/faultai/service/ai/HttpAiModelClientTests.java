package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HttpAiModelClientTests {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpAiModelClient client = new HttpAiModelClient(new AiProperties(), objectMapper);

    @Test
    void readsFinalMessageInsteadOfPrecedingReasoningText() throws Exception {
        var response = objectMapper.readTree("""
                {"output":[
                  {"type":"reasoning","content":[{"type":"reasoning_text","text":"模型推理过程，不是 JSON"}]},
                  {"type":"message","content":[{"type":"output_text","text":"{\\"documentSummary\\":{}}"}]}
                ]}
                """);

        assertThat(client.extractOutputText(response)).isEqualTo("{\"documentSummary\":{}}");
    }

    @Test
    void sendsAlibabaSupportedReasoningEffort() {
        AiProperties properties = new AiProperties();
        properties.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        properties.setReasoningEffort("xhigh");
        HttpAiModelClient alibabaClient = new HttpAiModelClient(properties, objectMapper);

        assertThat(alibabaClient.sendsReasoningEffort()).isTrue();
        assertThat(alibabaClient.validatedReasoningEffort()).isEqualTo("xhigh");
    }

    @Test
    void unwrapsAlibabaMarkdownJsonResponse() throws Exception {
        AiProperties properties = new AiProperties();
        properties.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        HttpAiModelClient alibabaClient = new HttpAiModelClient(properties, objectMapper);
        var response = objectMapper.readTree("""
                {"output_text":"```json\\n{\\"documentSummary\\":{}}\\n```"}
                """);

        assertThat(alibabaClient.extractOutputText(response)).isEqualTo("{\"documentSummary\":{}}");
    }

    @Test
    void readsAlibabaChatCompletionContent() throws Exception {
        AiProperties properties = new AiProperties();
        properties.setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        HttpAiModelClient alibabaClient = new HttpAiModelClient(properties, objectMapper);
        var response = objectMapper.readTree("""
                {"choices":[{"message":{"content":"{\\"documentSummary\\":{}}"}}]}
                """);

        assertThat(alibabaClient.extractOutputText(response)).isEqualTo("{\"documentSummary\":{}}");
    }
}
