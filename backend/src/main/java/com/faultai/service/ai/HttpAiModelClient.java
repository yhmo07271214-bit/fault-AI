package com.faultai.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.faultai.config.AiProperties;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.semantic.FaultSemanticAiInput;
import com.faultai.service.debug.DebugTrace;
import com.faultai.service.debug.DebugTraceContext;
import com.faultai.service.debug.RecognitionTimingCollector;
import com.faultai.service.debug.AiTraceContext;
import com.faultai.service.debug.AiTraceRecord;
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
    private enum OutputContract { LEGACY, MINIMAL }
    private static final Logger log = LoggerFactory.getLogger(HttpAiModelClient.class);
    private static final Set<String> REASONING_EFFORTS = Set.of("none", "minimal", "low", "medium", "high", "xhigh", "max");
    private final AiProperties properties;
    private final ObjectMapper objectMapper;

    public HttpAiModelClient(AiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @Override
    public String recognize(PromptDefinition prompt, ParsedDocumentResponse document) {
        return recognizeStructured(prompt, document, OutputContract.LEGACY);
    }

    @Override
    public String recognizeMinimal(PromptDefinition prompt, ParsedDocumentResponse document) {
        return recognizeStructured(prompt, document, OutputContract.MINIMAL);
    }

    private String recognizeStructured(PromptDefinition prompt, ParsedDocumentResponse document, OutputContract contract) {
        AiProperties.ModelProfile profile = properties.getText();
        AiTraceRecord aiTrace = AiTraceContext.current();
        if (aiTrace != null) aiTrace.semanticMode(contract.name().toLowerCase(Locale.ROOT));
        if (aiTrace != null) aiTrace.requestContext(profile.getModel(), traceReasoningEffort(profile), profile.getTemperature(), profile.getTimeout(), prompt.version());
        if (!isConfigured(profile)) {
            if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", new AiNotConfiguredException());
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
                trace.line("AI_ROUTE=text\nSEMANTIC_MODE=" + contract.name().toLowerCase(Locale.ROOT) + "\nAI_MODEL=" + profile.getModel() + "\nAI_BASE_URL_HOST=" + DebugTrace.hostOnly(profile.getBaseUrl())
                        + "\nAI_INPUT_MODE=" + profile.getInputMode() + "\nAI_REASONING_EFFORT=" + loggedReasoningEffort(profile)
                        + "\ntemperature=" + loggedTemperature(profile) + "\ntimeout=" + profile.getTimeout() + "\npromptVersion=" + prompt.version()
                        + "\nAPI_KEY=<not logged>");
            }
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("model", profile.getModel());
            if (!usesAlibabaResponsesApi(profile)) requestBody.put("store", false);
            JsonNode schema = contract == OutputContract.MINIMAL
                    ? FaultSemanticAiDraftSchema.json(objectMapper) : FaultSemanticDraftSchema.json(objectMapper);
            String schemaName = contract == OutputContract.MINIMAL ? "fault_semantic_ai_draft" : "fault_semantic_draft";
            if (usesAlibabaResponsesApi(profile)) {
                requestBody.put("reasoning_effort", validatedReasoningEffort(profile));
            } else if (sendsReasoningEffort(profile)) {
                requestBody.putObject("reasoning").put("effort", validatedReasoningEffort(profile));
            }
            if (profile.getTemperature() != null) {
                requestBody.put("temperature", profile.getTemperature());
            }
            log.info("AI invocation request_time={} model={} reasoning_effort={} temperature={} input_mode={} prompt_version={}",
                    requestTime, profile.getModel(), loggedReasoningEffort(profile), loggedTemperature(profile), "structured", prompt.version());
            String systemPrompt = prompt.system();
            // Keep the random local documentId in application DTOs and diagnostics, but never send it to the provider.
            String documentJson = objectMapper.writeValueAsString(FaultSemanticAiInput.from(document));
            String documentPrompt = prompt.renderUserPrompt("{{documentJson}}", documentJson);
            if (usesAlibabaResponsesApi(profile)) {
                ArrayNode messages = requestBody.putArray("messages");
                addChatMessage(messages, "system", systemPrompt);
                addChatMessage(messages, "user", documentPrompt);
                ObjectNode responseFormat = requestBody.putObject("response_format");
                responseFormat.put("type", "json_schema");
                ObjectNode jsonSchema = responseFormat.putObject("json_schema");
                jsonSchema.put("name", schemaName);
                jsonSchema.put("strict", true);
                jsonSchema.set("schema", schema);
            } else {
                ArrayNode input = requestBody.putArray("input");
                addMessage(input, "system", systemPrompt);
                addMessage(input, "user", documentPrompt);
                ObjectNode format = requestBody.putObject("text").putObject("format");
                format.put("type", "json_schema");
                format.put("name", schemaName);
                // DeepSeek's Responses API accepts JSON Schema but does not document the OpenAI-specific strict field.
                if (!usesDeepSeekResponsesApi(profile)) {
                    format.put("strict", true);
                }
                format.set("schema", schema);
            }
            if (aiTrace != null) aiTrace.requestPayload(systemPrompt, documentPrompt, documentJson, objectMapper.writeValueAsString(schema),
                    usesAlibabaResponsesApi(profile) || !usesDeepSeekResponsesApi(profile));
            if (trace != null) {
                trace.stage(3, "FINAL_AI_PROMPT_REQUEST_PAYLOAD");
                if (aiTrace == null || aiTrace.rawEnabled()) {
                    trace.line("System Prompt:\n" + systemPrompt);
                    trace.json("JSON Schema / Structured Request Payload", requestBody, objectMapper);
                } else trace.line("Prompt and request payload omitted because AI_TRACE_RAW_ENABLED=false.");
            }

            String endpoint = usesAlibabaResponsesApi(profile) ? "/chat/completions" : "/responses";
            HttpRequest request = HttpRequest.newBuilder(URI.create(normalizeBaseUrl(profile.getBaseUrl()) + endpoint))
                    .timeout(profile.getTimeout())
                    .header("Authorization", "Bearer " + profile.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody)))
                    .build();
            if (timing != null) timing.promptBuild(Duration.ofNanos(System.nanoTime() - promptBuildStartedAt).toMillis());
            if (timing != null) timing.aiCallStart();
            if (aiTrace != null) aiTrace.providerStarted();
            HttpResponse<String> response;
            try {
                response = HttpClient.newBuilder().connectTimeout(profile.getTimeout()).build()
                        .send(request, HttpResponse.BodyHandlers.ofString());
            } catch (Exception exception) {
                if (aiTrace != null) aiTrace.providerFailed(exception);
                throw exception;
            }
            if (timing != null) timing.aiCallEnd();
            if (aiTrace != null) {
                aiTrace.providerCompleted(response.statusCode(), response.body());
            }
            if (trace != null) {
                trace.stage(4, "RAW_AI_PROVIDER_RESPONSE");
                if (aiTrace == null || aiTrace.rawEnabled()) trace.line(response.body());
                else trace.line("Provider response omitted because AI_TRACE_RAW_ENABLED=false.");
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = upstreamErrorMessage(response.body());
                log.warn("AI service returned HTTP {}: {}", response.statusCode(), detail);
                AiServiceException exception = new AiServiceException("AI 服务调用失败（HTTP " + response.statusCode() + "）：" + detail);
                if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", exception);
                throw exception;
            }
            JsonNode providerJson = objectMapper.readTree(response.body());
            if (aiTrace != null) {
                aiTrace.tokenUsage(providerJson);
                if (trace != null) trace.line(aiTrace.tokenUsageLine());
            }
            log.info("AI invocation completed request_time={} elapsed_ms={} model={}", requestTime,
                    Duration.ofNanos(System.nanoTime() - startedAtNanos).toMillis(), profile.getModel());
            String rawModelResponse = extractOutputText(providerJson, profile);
            if (aiTrace != null) aiTrace.rawModelResponse(rawModelResponse);
            return rawModelResponse;
        } catch (AiServiceException exception) {
            if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", exception);
            throw exception;
        } catch (Exception exception) {
            if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", exception);
            log.warn("AI request did not complete: {}: {}", exception.getClass().getSimpleName(), exception.getMessage());
            throw new AiServiceException("AI 服务调用失败，请检查后端 AI 配置和网络连接。", exception);
        }
    }

    /** Sends the original image as multimodal content and keeps structured output enabled. */
    public String recognizeImage(PromptDefinition prompt, byte[] imageBytes, String mediaType, String fileName) {
        AiProperties.ModelProfile profile = properties.getVision();
        AiTraceRecord aiTrace = AiTraceContext.current();
        if (aiTrace != null) aiTrace.requestContext(profile.getModel(), traceReasoningEffort(profile), profile.getTemperature(), profile.getTimeout(), prompt.version());
        if (!configuredModelSupportsImage(profile)) {
            if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", new ImageInputNotSupportedException());
            throw new ImageInputNotSupportedException();
        }
        if (!isConfigured(profile)) {
            if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", new AiNotConfiguredException());
            throw new AiNotConfiguredException();
        }
        try {
            long promptBuildStartedAt = System.nanoTime();
            RecognitionTimingCollector timing = DebugTraceContext.timing();
            DebugTrace trace = DebugTraceContext.current();
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("model", profile.getModel());
            if (!usesAlibabaResponsesApi(profile)) requestBody.put("store", false);
            if (usesAlibabaResponsesApi(profile)) requestBody.put("reasoning_effort", validatedReasoningEffort(profile));
            else if (sendsReasoningEffort(profile)) requestBody.putObject("reasoning").put("effort", validatedReasoningEffort(profile));
            if (profile.getTemperature() != null) requestBody.put("temperature", profile.getTemperature());
            log.info("AI invocation route=vision model={} reasoning_effort={} temperature={} prompt_version={}",
                    profile.getModel(), loggedReasoningEffort(profile), loggedTemperature(profile), prompt.version());
            String systemPrompt = prompt.system();
            String userPrompt = prompt.renderUserPrompt("{{fileName}}", fileName);
            String imageDataUrl = "data:" + mediaType + ";base64," + Base64.getEncoder().encodeToString(imageBytes);
            JsonNode schema = VisionFaultSemanticDraftSchema.json(objectMapper);
            if (usesAlibabaResponsesApi(profile)) {
                ArrayNode messages = requestBody.putArray("messages");
                addChatMessage(messages, "system", systemPrompt);
                ObjectNode user = messages.addObject().put("role", "user");
                ArrayNode content = user.putArray("content");
                content.addObject().put("type", "text").put("text", userPrompt);
                content.addObject().put("type", "image_url").putObject("image_url").put("url", imageDataUrl);
                ObjectNode format = requestBody.putObject("response_format");
                format.put("type", "json_schema");
                ObjectNode responseSchema = format.putObject("json_schema");
                responseSchema.put("name", "vision_fault_semantic_draft"); responseSchema.put("strict", true);
                responseSchema.set("schema", schema);
            } else {
                ArrayNode input = requestBody.putArray("input");
                addMessage(input, "system", systemPrompt);
                ObjectNode user = input.addObject().put("role", "user");
                ArrayNode content = user.putArray("content");
                content.addObject().put("type", "input_text").put("text", userPrompt);
                content.addObject().put("type", "input_image").put("image_url", imageDataUrl);
                ObjectNode format = requestBody.putObject("text").putObject("format");
                format.put("type", "json_schema"); format.put("name", "vision_fault_semantic_draft");
                if (!usesDeepSeekResponsesApi(profile)) format.put("strict", true);
                format.set("schema", schema);
            }
            if (aiTrace != null) aiTrace.requestPayload(systemPrompt, userPrompt, null, objectMapper.writeValueAsString(schema),
                    usesAlibabaResponsesApi(profile) || !usesDeepSeekResponsesApi(profile));
            if (trace != null) {
                trace.stage(3, "VISION_AI_PROMPT_REQUEST_PAYLOAD");
                if (aiTrace == null || aiTrace.rawEnabled()) trace.line("System Prompt:\n" + systemPrompt + "\nimageFile=" + fileName + " mediaType=" + mediaType + " bytes=" + imageBytes.length + "\nimagePayload=<not logged>");
                else trace.line("Prompt and image payload metadata omitted because AI_TRACE_RAW_ENABLED=false.");
            }
            String endpoint = usesAlibabaResponsesApi(profile) ? "/chat/completions" : "/responses";
            HttpRequest request = HttpRequest.newBuilder(URI.create(normalizeBaseUrl(profile.getBaseUrl()) + endpoint))
                    .timeout(profile.getTimeout()).header("Authorization", "Bearer " + profile.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody))).build();
            if (timing != null) timing.promptBuild(Duration.ofNanos(System.nanoTime() - promptBuildStartedAt).toMillis());
            if (timing != null) timing.aiCallStart();
            if (aiTrace != null) aiTrace.providerStarted();
            HttpResponse<String> response;
            try {
                response = HttpClient.newBuilder().connectTimeout(profile.getTimeout()).build().send(request, HttpResponse.BodyHandlers.ofString());
            } catch (Exception exception) {
                if (aiTrace != null) aiTrace.providerFailed(exception);
                throw exception;
            }
            if (timing != null) timing.aiCallEnd();
            if (aiTrace != null) { aiTrace.providerCompleted(response.statusCode(), response.body()); try { aiTrace.tokenUsage(objectMapper.readTree(response.body())); } catch (Exception ignored) { } }
            if (trace != null) { trace.stage(4, "RAW_VISION_PROVIDER_RESPONSE"); if (aiTrace == null || aiTrace.rawEnabled()) trace.line(response.body()); else trace.line("Provider response omitted because AI_TRACE_RAW_ENABLED=false."); }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                String detail = upstreamErrorMessage(response.body());
                if (detail.toLowerCase(Locale.ROOT).matches(".*(image|vision|multimodal).*(support|allow|capab).*")) {
                    ImageInputNotSupportedException exception = new ImageInputNotSupportedException();
                    if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", exception);
                    throw exception;
                }
                AiServiceException exception = new AiServiceException("AI 服务调用失败（HTTP " + response.statusCode() + "）：" + detail);
                if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", exception);
                throw exception;
            }
            String rawModelResponse = extractOutputText(objectMapper.readTree(response.body()), profile);
            if (aiTrace != null) aiTrace.rawModelResponse(rawModelResponse);
            return rawModelResponse;
        } catch (AiServiceException exception) { if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", exception); throw exception; }
        catch (Exception exception) { if (aiTrace != null) aiTrace.fail("PROVIDER_CALL", exception); throw new AiServiceException("AI 图片识别服务调用失败，请检查后端 AI 配置和网络连接。", exception); }
    }

    private void addMessage(ArrayNode input, String role, String text) {
        ObjectNode message = input.addObject();
        message.put("role", role);
        message.putArray("content").addObject().put("type", "input_text").put("text", text);
    }

    private void addChatMessage(ArrayNode messages, String role, String text) {
        messages.addObject().put("role", role).put("content", text);
    }

    String extractOutputText(JsonNode response, AiProperties.ModelProfile profile) {
        if (response.hasNonNull("output_text")) return normalizeProviderOutput(response.get("output_text").asText(), profile);
        JsonNode chatContent = response.path("choices").path(0).path("message").path("content");
        if (chatContent.isTextual()) return normalizeProviderOutput(chatContent.asText(), profile);
        for (JsonNode output : response.path("output")) {
            if (!"message".equals(output.path("type").asText())) {
                continue;
            }
            for (JsonNode content : output.path("content")) {
                if ("output_text".equals(content.path("type").asText()) && content.hasNonNull("text")) {
                    return normalizeProviderOutput(content.get("text").asText(), profile);
                }
            }
        }
        throw new AiServiceException("AI 服务未返回可读取的结构化内容。");
    }

    private String normalizeBaseUrl(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private boolean usesDeepSeekResponsesApi(AiProperties.ModelProfile profile) {
        return profile.getBaseUrl().toLowerCase(Locale.ROOT).contains("deepseek.com");
    }

    /** Known provider capability guard. Do not silently route a text-only configured model elsewhere. */
    private boolean configuredModelSupportsImage(AiProperties.ModelProfile profile) {
        if (!profile.isImageInputSupported()) return false;
        // DeepSeek's Responses API documents image input for deepseek-flash, not deepseek-v4-pro.
        return !usesDeepSeekResponsesApi(profile) || "deepseek-flash".equalsIgnoreCase(profile.getModel() == null ? "" : profile.getModel().trim());
    }

    private boolean usesAlibabaResponsesApi(AiProperties.ModelProfile profile) {
        String baseUrl = profile.getBaseUrl().toLowerCase(Locale.ROOT);
        return baseUrl.contains("dashscope.aliyuncs.com") || baseUrl.contains(".maas.aliyuncs.com");
    }

    private String normalizeProviderOutput(String outputText, AiProperties.ModelProfile profile) {
        if (!usesAlibabaResponsesApi(profile)) return outputText;
        String trimmed = outputText.trim();
        if (!trimmed.startsWith("```")) return trimmed;
        int firstLineEnd = trimmed.indexOf('\n');
        if (firstLineEnd < 0 || !trimmed.endsWith("```")) return trimmed;
        return trimmed.substring(firstLineEnd + 1, trimmed.length() - 3).trim();
    }

    boolean sendsReasoningEffort(AiProperties.ModelProfile profile) {
        return usesDeepSeekResponsesApi(profile) || usesAlibabaResponsesApi(profile);
    }

    String validatedReasoningEffort(AiProperties.ModelProfile profile) {
        String effort = profile.getReasoningEffort() == null ? "low" : profile.getReasoningEffort().trim().toLowerCase(Locale.ROOT);
        if (!REASONING_EFFORTS.contains(effort)) {
            throw new AiServiceException("AI_REASONING_EFFORT 仅支持 none、minimal、low、medium、high、xhigh、max。");
        }
        return effort;
    }

    private String loggedReasoningEffort(AiProperties.ModelProfile profile) {
        return sendsReasoningEffort(profile) ? validatedReasoningEffort(profile) : "not_sent";
    }

    private String traceReasoningEffort(AiProperties.ModelProfile profile) {
        if (!sendsReasoningEffort(profile)) return "not_sent";
        return profile.getReasoningEffort() == null ? null : profile.getReasoningEffort().trim().toLowerCase(Locale.ROOT);
    }

    private String loggedTemperature(AiProperties.ModelProfile profile) {
        return profile.getTemperature() == null ? "not_configured" : profile.getTemperature().toString();
    }

    private boolean isConfigured(AiProperties.ModelProfile profile) {
        return StringUtils.hasText(profile.getApiKey()) && StringUtils.hasText(profile.getBaseUrl()) && StringUtils.hasText(profile.getModel());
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
