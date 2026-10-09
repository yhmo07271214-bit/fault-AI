package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiProperties;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpAiModelClientTests {
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpAiModelClient client = new HttpAiModelClient(new AiProperties(), objectMapper);
    private final PromptDefinition visionPrompt = new PromptDefinition("test-vision", "prompt", "图片：{{fileName}}");

    @Test
    void readsFinalMessageInsteadOfPrecedingReasoningText() throws Exception {
        var response = objectMapper.readTree("""
                {"output":[
                  {"type":"reasoning","content":[{"type":"reasoning_text","text":"模型推理过程，不是 JSON"}]},
                  {"type":"message","content":[{"type":"output_text","text":"{\\"documentSummary\\":{}}"}]}
                ]}
                """);

        assertThat(client.extractOutputText(response, new AiProperties().getText())).isEqualTo("{\"documentSummary\":{}}");
    }

    @Test
    void sendsAlibabaSupportedReasoningEffort() {
        AiProperties properties = new AiProperties();
        properties.getText().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        properties.getText().setReasoningEffort("xhigh");
        HttpAiModelClient alibabaClient = new HttpAiModelClient(properties, objectMapper);

        assertThat(alibabaClient.sendsReasoningEffort(properties.getText())).isTrue();
        assertThat(alibabaClient.validatedReasoningEffort(properties.getText())).isEqualTo("xhigh");
    }

    @Test
    void unwrapsAlibabaMarkdownJsonResponse() throws Exception {
        AiProperties properties = new AiProperties();
        properties.getText().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        HttpAiModelClient alibabaClient = new HttpAiModelClient(properties, objectMapper);
        var response = objectMapper.readTree("""
                {"output_text":"```json\\n{\\"documentSummary\\":{}}\\n```"}
                """);

        assertThat(alibabaClient.extractOutputText(response, properties.getText())).isEqualTo("{\"documentSummary\":{}}");
    }

    @Test
    void readsAlibabaChatCompletionContent() throws Exception {
        AiProperties properties = new AiProperties();
        properties.getText().setBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1");
        HttpAiModelClient alibabaClient = new HttpAiModelClient(properties, objectMapper);
        var response = objectMapper.readTree("""
                {"choices":[{"message":{"content":"{\\"documentSummary\\":{}}"}}]}
                """);

        assertThat(alibabaClient.extractOutputText(response, properties.getText())).isEqualTo("{\"documentSummary\":{}}");
    }

    @Test
    void rejectsKnownTextOnlyDeepSeekModelBeforeSendingImage() {
        AiProperties properties = new AiProperties();
        properties.getVision().setBaseUrl("https://api.deepseek.com");
        properties.getVision().setModel("deepseek-v4-pro");
        HttpAiModelClient deepSeekClient = new HttpAiModelClient(properties, objectMapper);

        assertThatThrownBy(() -> deepSeekClient.recognizeImage(visionPrompt, new byte[] {1}, "image/png", "sample.png"))
                .isInstanceOf(ImageInputNotSupportedException.class)
                .hasMessage("CURRENT_MODEL_DOES_NOT_SUPPORT_IMAGE_INPUT");
    }

    @Test
    void sendsConfiguredPromptAndExistingJsonSchemaForWordRecognition() throws Exception {
        ArrayBlockingQueue<String> requestBodies = new ArrayBlockingQueue<>(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/responses", exchange -> {
            requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"output_text\":\"{}\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            AiProperties properties = new AiProperties();
            properties.getText().setBaseUrl("http://localhost:" + server.getAddress().getPort());
            properties.getText().setApiKey("test-key");
            HttpAiModelClient localClient = new HttpAiModelClient(properties, objectMapper);
            PromptDefinition prompt = new PromptDefinition("test-table-v1", "system text", "prefix {{documentJson}}");

            localClient.recognize(prompt, new ParsedDocumentResponse("doc", "sample.docx", 0, 0, java.util.List.of()));

            var request = objectMapper.readTree(requestBodies.poll(2, TimeUnit.SECONDS));
            assertThat(request.at("/text/format/type").asText()).isEqualTo("json_schema");
            assertThat(request.at("/text/format/schema/properties/steps").isMissingNode()).isFalse();
            assertThat(request.at("/input/0/content/0/text").asText()).isEqualTo("system text");
            assertThat(request.at("/input/1/content/0/text").asText())
                    .contains("prefix").contains("sample.docx")
                    .doesNotContain("documentId", "\"doc\"");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void minimalUsesIndependentSchemaWithTheSameInputAndModelParameters() throws Exception {
        ArrayBlockingQueue<String> requests = new ArrayBlockingQueue<>(2);
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/dashscope.aliyuncs.com/chat/completions", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = "{\"choices\":[{\"message\":{\"content\":\"{}\"}}]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            AiProperties properties = new AiProperties();
            properties.getText().setBaseUrl("http://localhost:" + server.getAddress().getPort() + "/dashscope.aliyuncs.com");
            properties.getText().setApiKey("test-key");
            properties.getText().setModel("same-model");
            properties.getText().setReasoningEffort("medium");
            HttpAiModelClient localClient = new HttpAiModelClient(properties, objectMapper);
            ParsedDocumentResponse document = new ParsedDocumentResponse("local-id", "sample.docx", 15, 0, List.of());
            PromptDefinition prompt = new PromptDefinition("test", "system", "document {{documentJson}}");

            localClient.recognize(prompt, document);
            localClient.recognizeMinimal(prompt, document);

            var legacy = objectMapper.readTree(requests.poll(2, TimeUnit.SECONDS));
            var minimal = objectMapper.readTree(requests.poll(2, TimeUnit.SECONDS));
            assertThat(legacy.path("model")).isEqualTo(minimal.path("model"));
            assertThat(legacy.path("reasoning_effort").asText()).isEqualTo("medium");
            assertThat(minimal.path("reasoning_effort")).isEqualTo(legacy.path("reasoning_effort"));
            assertThat(minimal.path("temperature")).isEqualTo(legacy.path("temperature"));
            assertThat(minimal.path("messages")).isEqualTo(legacy.path("messages"));
            assertThat(minimal.path("messages").toString()).doesNotContain("local-id");
            assertThat(legacy.at("/response_format/json_schema/name").asText()).isEqualTo("fault_semantic_draft");
            assertThat(minimal.at("/response_format/json_schema/name").asText()).isEqualTo("fault_semantic_ai_draft");
            assertThat(legacy.at("/response_format/json_schema/schema")).isEqualTo(FaultSemanticDraftSchema.json(objectMapper));
            assertThat(minimal.at("/response_format/json_schema/schema")).isEqualTo(FaultSemanticAiDraftSchema.json(objectMapper));
        } finally {
            server.stop(0);
        }
    }
}
