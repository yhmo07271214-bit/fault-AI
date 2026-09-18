package com.faultai.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.faultai.config.AiProperties;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.service.debug.DebugTrace;
import com.faultai.service.debug.DebugTraceContext;
import com.faultai.service.debug.RecognitionTimingCollector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** OpenAI-compatible Responses API transport; model details stay in environment configuration. */
@Component
public class HttpAiModelClient implements AiModelClient {
    private static final Logger log = LoggerFactory.getLogger(HttpAiModelClient.class);
    private static final Set<String> REASONING_EFFORTS = Set.of("none", "minimal", "low", "medium", "high", "xhigh", "max");
    private final AiProperties properties;
    private final ObjectMapper objectMapper;

    public HttpAiModelClient(AiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String recognize(String systemPrompt, ParsedDocumentResponse document) {
        if (!StringUtils.hasText(properties.getApiKey()) || !StringUtils.hasText(properties.getBaseUrl()) || !StringUtils.hasText(properties.getModel())) {
            throw new AiNotConfiguredException();
        }
        try {
            Instant requestTime = Instant.now();
            long startedAtNanos = System.nanoTime();
            long promptBuildStartedAt = System.nanoTime();
            DebugTrace trace = DebugTraceContext.current();
            RecognitionTimingCollector timing = DebugTraceContext.timing();
            if (trace != null) {
                trace.stage(2, "AI_REQUEST_CONFIG");
                trace.line("AI_MODEL=" + properties.getModel() + "\nAI_BASE_URL_HOST=" + DebugTrace.hostOnly(properties.getBaseUrl())
                        + "\nAI_INPUT_MODE=" + properties.getInputMode() + "\nAI_REASONING_EFFORT=" + loggedReasoningEffort()
                        + "\ntemperature=" + loggedTemperature() + "\ntimeout=" + properties.getTimeout() + "\npromptVersion=" + FaultSemanticPrompt.VERSION
                        + "\nAPI_KEY=<not logged>");
            }
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("model", properties.getModel());
            if (!usesAlibabaResponsesApi()) requestBody.put("store", false);
            if (usesAlibabaResponsesApi()) {
                requestBody.put("reasoning_effort", validatedReasoningEffort());
            } else if (sendsReasoningEffort()) {
                requestBody.putObject("reasoning").put("effort", validatedReasoningEffort());
            }
            if (properties.getTemperature() != null) {
                requestBody.put("temperature", properties.getTemperature());
            }
            log.info("AI invocation request_time={} model={} reasoning_effort={} temperature={} input_mode={} prompt_version={}",
                    requestTime, properties.getModel(), loggedReasoningEffort(), loggedTemperature(), "structured", FaultSemanticPrompt.VERSION);
            String documentPrompt = "以下是本次 Word 的结构化解析 JSON。请只依据它输出 Fault Semantic Draft：\n" + objectMapper.writeValueAsString(document);
            if (usesAlibabaResponsesApi()) {
                ArrayNode messages = requestBody.putArray("messages");
                addChatMessage(messages, "system", systemPrompt);
                addChatMessage(messages, "user", documentPrompt);
                ObjectNode responseFormat = requestBody.putObject("response_format");
                responseFormat.put("type", "json_schema");
                ObjectNode jsonSchema = responseFormat.putObject("json_schema");
                jsonSchema.put("name", "fault_semantic_draft");
                jsonSchema.put("strict", true);
                jsonSchema.set("schema", FaultSemanticDraftSchema.json(objectMapper));
            } else {
                ArrayNode input = requestBody.putArray("input");
                addMessage(input, "system", systemPrompt);
                addMessage(input, "user", documentPrompt);
                ObjectNode format = requestBody.putObject("text").putObject("format");
                format.put("type", "json_schema");
                format.put("name", "fault_semantic_draft");
                // DeepSeek's Responses API accepts JSON Schema but does not document the OpenAI-specific strict field.
                if (!usesDeepSeekResponsesApi()) {
                    format.put("strict", true);
                }
                format.set("schema", FaultSemanticDraftSchema.json(objectMapper));
            }
            if (trace != null) {
                trace.stage(3, "FINAL_AI_PROMPT_REQUEST_PAYLOAD");
                trace.line("System Prompt:\n" + systemPrompt);
                trace.json("JSON Schema / Structured Request Payload", requestBody, objectMapper);
            }

            String endpoint = usesAlibabaResponsesApi() ? "/chat/completions" : "/responses";
            HttpRequest request = HttpRequest.newBuilder(URI.create(normalizeBaseUrl(properties.getBaseUrl()) + endpoint))
                    .timeout(properties.getTimeout())
                    .header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody)))
                    .build();
            if (timing != null) timing.promptBuild(Duration.ofNanos(System.nanoTime() - promptBuildStartedAt).toMillis());
            if (timing != null) timing.aiCallStart();
            HttpResponse<String> response = HttpClient.newBuilder().connectTimeout(properties.getTimeout()).build()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (timing != null) timing.aiCallEnd();
            if (trace != null) {
                trace.stage(4, "RAW_AI_PROVIDER_RESPONSE");
                trace.line(response.body());
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = upstreamErrorMessage(response.body());
                log.warn("AI service returned HTTP {}: {}", response.statusCode(), detail);
                throw new AiServiceException("AI 服务调用失败（HTTP " + response.statusCode() + "）：" + detail);
            }
            log.info("AI invocation completed request_time={} elapsed_ms={} model={}", requestTime,
                    Duration.ofNanos(System.nanoTime() - startedAtNanos).toMillis(), properties.getModel());
            return extractOutputText(objectMapper.readTree(response.body()));
        } catch (AiServiceException exception) {
            throw exception;
        } catch (Exception exception) {
            log.warn("AI request did not complete: {}: {}", exception.getClass().getSimpleName(), exception.getMessage());
            throw new AiServiceException("AI 服务调用失败，请检查后端 AI 配置和网络连接。", exception);
        }
    }

    /** Sends the original image as multimodal content and keeps structured output enabled. */
    public String recognizeImage(String systemPrompt, byte[] imageBytes, String mediaType, String fileName) {
        if (!configuredModelSupportsImage()) throw new ImageInputNotSupportedException();
        if (!StringUtils.hasText(properties.getApiKey()) || !StringUtils.hasText(properties.getBaseUrl()) || !StringUtils.hasText(properties.getModel())) {
            throw new AiNotConfiguredException();
        }
        try {
            long promptBuildStartedAt = System.nanoTime();
            RecognitionTimingCollector timing = DebugTraceContext.timing();
            DebugTrace trace = DebugTraceContext.current();
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("model", properties.getModel());
            if (!usesAlibabaResponsesApi()) requestBody.put("store", false);
            if (usesAlibabaResponsesApi()) requestBody.put("reasoning_effort", validatedReasoningEffort());
            else if (sendsReasoningEffort()) requestBody.putObject("reasoning").put("effort", validatedReasoningEffort());
            if (properties.getTemperature() != null) requestBody.put("temperature", properties.getTemperature());
            String prompt = "请理解随附的故障流程图图片并仅输出 VisionFaultSemanticDraft。图片文件名：" + fileName;
            String imageDataUrl = "data:" + mediaType + ";base64," + Base64.getEncoder().encodeToString(imageBytes);
            if (usesAlibabaResponsesApi()) {
                ArrayNode messages = requestBody.putArray("messages");
                addChatMessage(messages, "system", systemPrompt);
                ObjectNode user = messages.addObject().put("role", "user");
                ArrayNode content = user.putArray("content");
                content.addObject().put("type", "text").put("text", prompt);
                content.addObject().put("type", "image_url").putObject("image_url").put("url", imageDataUrl);
                ObjectNode format = requestBody.putObject("response_format");
                format.put("type", "json_schema");
                ObjectNode schema = format.putObject("json_schema");
                schema.put("name", "vision_fault_semantic_draft"); schema.put("strict", true);
                schema.set("schema", VisionFaultSemanticDraftSchema.json(objectMapper));
            } else {
                ArrayNode input = requestBody.putArray("input");
                addMessage(input, "system", systemPrompt);
                ObjectNode user = input.addObject().put("role", "user");
                ArrayNode content = user.putArray("content");
                content.addObject().put("type", "input_text").put("text", prompt);
                content.addObject().put("type", "input_image").put("image_url", imageDataUrl);
                ObjectNode format = requestBody.putObject("text").putObject("format");
                format.put("type", "json_schema"); format.put("name", "vision_fault_semantic_draft");
                if (!usesDeepSeekResponsesApi()) format.put("strict", true);
                format.set("schema", VisionFaultSemanticDraftSchema.json(objectMapper));
            }
            if (trace != null) {
                trace.stage(3, "VISION_AI_PROMPT_REQUEST_PAYLOAD");
                trace.line("System Prompt:\n" + systemPrompt + "\nimageFile=" + fileName + " mediaType=" + mediaType + " bytes=" + imageBytes.length + "\nimagePayload=<not logged>");
            }
            String endpoint = usesAlibabaResponsesApi() ? "/chat/completions" : "/responses";
            HttpRequest request = HttpRequest.newBuilder(URI.create(normalizeBaseUrl(properties.getBaseUrl()) + endpoint))
                    .timeout(properties.getTimeout()).header("Authorization", "Bearer " + properties.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody))).build();
            if (timing != null) timing.promptBuild(Duration.ofNanos(System.nanoTime() - promptBuildStartedAt).toMillis());
            if (timing != null) timing.aiCallStart();
            HttpResponse<String> response = HttpClient.newBuilder().connectTimeout(properties.getTimeout()).build().send(request, HttpResponse.BodyHandlers.ofString());
            if (timing != null) timing.aiCallEnd();
            if (trace != null) { trace.stage(4, "RAW_VISION_PROVIDER_RESPONSE"); trace.line(response.body()); }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = upstreamErrorMessage(response.body());
                if (detail.toLowerCase(Locale.ROOT).matches(".*(image|vision|multimodal).*(support|allow|capab).*")) throw new ImageInputNotSupportedException();
                throw new AiServiceException("AI 服务调用失败（HTTP " + response.statusCode() + "）：" + detail);
            }
            return extractOutputText(objectMapper.readTree(response.body()));
        } catch (AiServiceException exception) { throw exception; }
        catch (Exception exception) { throw new AiServiceException("AI 图片识别服务调用失败，请检查后端 AI 配置和网络连接。", exception); }
    }

    private void addMessage(ArrayNode input, String role, String text) {
        ObjectNode message = input.addObject();
        message.put("role", role);
        message.putArray("content").addObject().put("type", "input_text").put("text", text);
    }

    private void addChatMessage(ArrayNode messages, String role, String text) {
        messages.addObject().put("role", role).put("content", text);
    }

    String extractOutputText(JsonNode response) {
        if (response.hasNonNull("output_text")) return normalizeProviderOutput(response.get("output_text").asText());
        JsonNode chatContent = response.path("choices").path(0).path("message").path("content");
        if (chatContent.isTextual()) return normalizeProviderOutput(chatContent.asText());
        for (JsonNode output : response.path("output")) {
            if (!"message".equals(output.path("type").asText())) {
                continue;
            }
            for (JsonNode content : output.path("content")) {
                if ("output_text".equals(content.path("type").asText()) && content.hasNonNull("text")) {
                    return normalizeProviderOutput(content.get("text").asText());
                }
            }
        }
        throw new AiServiceException("AI 服务未返回可读取的结构化内容。");
    }

    private String normalizeBaseUrl(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private boolean usesDeepSeekResponsesApi() {
        return properties.getBaseUrl().toLowerCase(Locale.ROOT).contains("deepseek.com");
    }

    /** Known provider capability guard. Do not silently route a text-only configured model elsewhere. */
    private boolean configuredModelSupportsImage() {
        if (!properties.isImageInputSupported()) return false;
        // DeepSeek's Responses API documents image input for deepseek-flash, not deepseek-v4-pro.
        return !usesDeepSeekResponsesApi() || "deepseek-flash".equalsIgnoreCase(properties.getModel() == null ? "" : properties.getModel().trim());
    }

    private boolean usesAlibabaResponsesApi() {
        String baseUrl = properties.getBaseUrl().toLowerCase(Locale.ROOT);
        return baseUrl.contains("dashscope.aliyuncs.com") || baseUrl.contains(".maas.aliyuncs.com");
    }

    private String normalizeProviderOutput(String outputText) {
        if (!usesAlibabaResponsesApi()) return outputText;
        String trimmed = outputText.trim();
        if (!trimmed.startsWith("```")) return trimmed;
        int firstLineEnd = trimmed.indexOf('\n');
        if (firstLineEnd < 0 || !trimmed.endsWith("```")) return trimmed;
        return trimmed.substring(firstLineEnd + 1, trimmed.length() - 3).trim();
    }

    boolean sendsReasoningEffort() {
        return usesDeepSeekResponsesApi() || usesAlibabaResponsesApi();
    }

    String validatedReasoningEffort() {
        String effort = properties.getReasoningEffort() == null ? "low" : properties.getReasoningEffort().trim().toLowerCase(Locale.ROOT);
        if (!REASONING_EFFORTS.contains(effort)) {
            throw new AiServiceException("AI_REASONING_EFFORT 仅支持 none、minimal、low、medium、high、xhigh、max。");
        }
        return effort;
    }

    private String loggedReasoningEffort() {
        return sendsReasoningEffort() ? validatedReasoningEffort() : "not_sent";
    }

    private String loggedTemperature() {
        return properties.getTemperature() == null ? "not_configured" : properties.getTemperature().toString();
    }

    private String upstreamErrorMessage(String responseBody) {
        try {
            JsonNode error = objectMapper.readTree(responseBody).path("error");
            if (error.hasNonNull("message")) {
                return compact(error.get("message").asText());
            }
        } catch (Exception ignored) {
            // Preserve a safe generic error below when the upstream body is not JSON.
        }
        return "上游服务未提供可读取的错误详情。";
    }

    private String compact(String message) {
        String singleLine = message.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 400 ? singleLine : singleLine.substring(0, 400) + "…";
    }
}
