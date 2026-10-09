package com.faultai.service.debug;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

/** Collects diagnostics only; none of its checks participate in recognition decisions. */
public final class AiTraceRecord {
    private static final Logger log = LoggerFactory.getLogger(AiTraceRecord.class);
    private static final Pattern MACHINE_SAFE_ID = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]*");
    private final boolean enabled;
    private final boolean rawEnabled;
    private final Map<String, Object> summary = new LinkedHashMap<>();
    private final Map<String, Object> detail = new LinkedHashMap<>();
    private Instant providerStart;

    public AiTraceRecord(boolean enabled, boolean rawEnabled, String requestId, String sourceType, String fileName) {
        this.enabled = enabled;
        this.rawEnabled = rawEnabled;
        summary.put("requestId", requestId);
        summary.put("timestamp", Instant.now().toString());
        summary.put("sourceType", sourceType);
        summary.put("fileName", fileName);
        putNullDefaults();
    }

    private void putNullDefaults() {
        for (String field : List.of("semanticMode", "model", "reasoningEffort", "temperature", "timeout", "promptVersion", "providerStartAt", "providerEndAt",
                "providerMs", "httpStatus", "providerRequestSuccess", "inputTokens", "outputTokens", "reasoningTokens", "totalTokens",
                "rawResponseChars", "rawResponseSha256", "responseJsonParseSuccess", "responseJsonParseMs", "semanticDraftBuildSuccess",
                "semanticDraftBuildMs", "validationSuccess", "validationMs", "missingIdCount", "blankIdCount", "duplicateIdCount",
                "invalidIdCount", "brokenReferenceCount", "localDocumentId", "localDocumentIdSentToAi", "temperatureSource",
                "semanticInputFingerprint", "providerRequestFingerprint", "schemaStrict", "finalStatus", "finalStatusSource", "actionCount",
                "questionCount", "endCount", "branchCount", "semanticStepCount", "semanticBranchCount", "yesNoDecisionCount",
                "choiceDecisionCount", "noneDecisionCount", "semanticIssueCount", "semanticBlockingIssueCount",
                "semanticWarningIssueCount", "semanticInfoIssueCount", "semanticBlockingIssueTypes", "faultDraftReviewCount",
                "faultDraftReviewTypes", "canonicalReviewCount", "errorStage", "errorType", "errorMessage")) {
            summary.put(field, null);
        }
        summary.put("semanticStepsEmpty", false);
        summary.put("unknownSemanticIssueCodeCount", 0);
        summary.put("unknownSemanticIssueCodes", new LinkedHashMap<String, Integer>());
    }

    public boolean enabled() { return enabled; }
    public boolean rawEnabled() { return rawEnabled; }
    public void semanticMode(String mode) { summary.put("semanticMode", mode); }
    Map<String, Object> summary() { return summary; }
    Map<String, Object> detail() { return detail; }

    public void requestContext(String model, String reasoningEffort, Object temperature, Object timeout, String promptVersion) {
        summary.put("model", model);
        summary.put("reasoningEffort", reasoningEffort);
        summary.put("temperature", temperature);
        summary.put("temperatureSource", temperature == null ? "PROVIDER_DEFAULT" : "APPLICATION_CONFIG");
        summary.put("timeout", timeout == null ? null : timeout.toString());
        summary.put("promptVersion", promptVersion);
    }

    public void requestPayload(String systemPrompt, String userPrompt, String documentJson, String schemaJson) {
        requestPayload(systemPrompt, userPrompt, documentJson, schemaJson, null);
    }

    public void requestPayload(String systemPrompt, String userPrompt, String documentJson, String schemaJson, Boolean schemaStrict) {
        fingerprint("systemPrompt", systemPrompt);
        fingerprint("userPrompt", userPrompt);
        fingerprint("documentJson", documentJson);
        fingerprint("schema", schemaJson);
        summary.put("schemaStrict", schemaStrict);
        summary.put("semanticInputFingerprint", documentJson == null ? null : sha256(documentJson));
        summary.put("providerRequestFingerprint", sha256(providerRequestCanonicalForm(systemPrompt, userPrompt, schemaJson, schemaStrict)));
    }

    /** Records the locally generated document ID without allowing it to leak into provider input. */
    public void localDocument(String documentId) {
        summary.put("localDocumentId", documentId);
        summary.put("localDocumentIdSentToAi", false);
    }

    public void semanticStepsEmpty(boolean empty) {
        summary.put("semanticStepsEmpty", empty);
    }

    @SuppressWarnings("unchecked")
    public void unknownSemanticIssueCode(String issueCode, String severity, String message, String stepAiLocalId, Integer branchIndex) {
        String code = StringUtils.hasText(issueCode) ? issueCode : "<blank>";
        Map<String, Integer> codes = (Map<String, Integer>) summary.get("unknownSemanticIssueCodes");
        codes.merge(code, 1, Integer::sum);
        summary.put("unknownSemanticIssueCodeCount", ((Integer) summary.get("unknownSemanticIssueCodeCount")) + 1);
        log.info("[AI_UNKNOWN_ISSUE_CODE] requestId={} issueCode={} severity={} message={} stepAiLocalId={} branchIndex={}",
                summary.get("requestId"), code, severity, compact(message), stepAiLocalId, branchIndex);
    }

    private String providerRequestCanonicalForm(String systemPrompt, String userPrompt, String schemaJson, Boolean schemaStrict) {
        StringBuilder canonical = new StringBuilder();
        appendCanonical(canonical, "model", summary.get("model"));
        Object reasoningEffort = summary.get("reasoningEffort");
        if (reasoningEffort != null && !"not_sent".equals(reasoningEffort)) appendCanonical(canonical, "reasoningEffort", reasoningEffort);
        if (summary.get("temperature") != null) appendCanonical(canonical, "temperature", summary.get("temperature"));
        appendCanonical(canonical, "systemPrompt", systemPrompt);
        appendCanonical(canonical, "userPrompt", userPrompt);
        appendCanonical(canonical, "jsonSchema", schemaJson);
        if (schemaStrict != null) appendCanonical(canonical, "schemaStrict", schemaStrict);
        return canonical.toString();
    }

    private void appendCanonical(StringBuilder target, String key, Object value) {
        String text = value == null ? "" : String.valueOf(value);
        target.append(key).append(':').append(text.length()).append(':').append(text).append('\n');
    }

    private void fingerprint(String prefix, String value) {
        summary.put(prefix + "Chars", value == null ? null : value.length());
        summary.put(prefix + "Sha256", value == null ? null : sha256(value));
    }

    public void providerStarted() {
        providerStart = Instant.now();
        summary.put("providerStartAt", providerStart.toString());
    }

    public void providerCompleted(int httpStatus, String providerResponse) {
        Instant end = Instant.now();
        summary.put("providerEndAt", end.toString());
        summary.put("providerMs", providerStart == null ? null : Duration.between(providerStart, end).toMillis());
        summary.put("httpStatus", httpStatus);
        summary.put("providerRequestSuccess", httpStatus >= 200 && httpStatus < 300);
        if (rawEnabled) detail.put("providerResponse", providerResponse);
    }

    public void providerFailed(Throwable exception) {
        Instant end = Instant.now();
        summary.put("providerEndAt", end.toString());
        summary.put("providerMs", providerStart == null ? null : Duration.between(providerStart, end).toMillis());
        summary.put("providerRequestSuccess", false);
        fail("PROVIDER_CALL", exception);
    }

    public void tokenUsage(JsonNode providerResponse) {
        JsonNode usage = providerResponse.path("usage");
        summary.put("inputTokens", number(usage, "input_tokens", "prompt_tokens"));
        summary.put("outputTokens", number(usage, "output_tokens", "completion_tokens"));
        summary.put("reasoningTokens", firstNumber(usage.path("output_tokens_details"), "reasoning_tokens", "reasoningTokens"));
        if (summary.get("reasoningTokens") == null) summary.put("reasoningTokens", firstNumber(usage.path("completion_tokens_details"), "reasoning_tokens", "reasoningTokens"));
        if (summary.get("reasoningTokens") == null) summary.put("reasoningTokens", number(usage, "reasoning_tokens", "reasoningTokens"));
        summary.put("totalTokens", number(usage, "total_tokens", "totalTokens"));
    }

    public String tokenUsageLine() {
        return "AI_INPUT_TOKENS=" + summary.get("inputTokens")
                + "\nAI_OUTPUT_TOKENS=" + summary.get("outputTokens")
                + "\nAI_REASONING_TOKENS=" + summary.get("reasoningTokens")
                + "\nAI_TOTAL_TOKENS=" + summary.get("totalTokens");
    }

    private Long number(JsonNode node, String first, String second) { return firstNumber(node, first, second); }
    private Long firstNumber(JsonNode node, String... names) {
        for (String name : names) if (node.hasNonNull(name) && node.get(name).canConvertToLong()) return node.get(name).longValue();
        return null;
    }

    public void rawModelResponse(String rawResponse) {
        fingerprint("rawResponse", rawResponse);
        if (rawEnabled) detail.put("rawResponse", rawResponse);
    }

    public void responseJsonParse(boolean success, long elapsedMs) {
        summary.put("responseJsonParseSuccess", success);
        summary.put("responseJsonParseMs", elapsedMs);
    }

    public void semanticDraftBuild(boolean success, long elapsedMs) {
        summary.put("semanticDraftBuildSuccess", success);
        summary.put("semanticDraftBuildMs", elapsedMs);
    }

    public void validation(boolean success, long elapsedMs) {
        summary.put("validationSuccess", success);
        summary.put("validationMs", elapsedMs);
    }

    public void inspectWordIds(JsonNode draft) {
        JsonNode steps = draft.path("steps");
        if (!steps.isArray()) return;
        int missing = 0, blank = 0, invalid = 0, duplicates = 0, broken = 0;
        Map<String, Integer> ids = new LinkedHashMap<>();
        List<String> missingIds = new ArrayList<>(), blankIds = new ArrayList<>(), invalidIds = new ArrayList<>();
        for (int index = 0; index < steps.size(); index++) {
            JsonNode step = steps.get(index);
            JsonNode id = step.get("aiLocalId");
            String location = "steps[" + index + "].aiLocalId";
            if (id == null) { missing++; missingIds.add(location); continue; }
            String value = id.isTextual() ? id.asText() : null;
            if (!StringUtils.hasText(value)) { blank++; blankIds.add(location); continue; }
            ids.merge(value, 1, Integer::sum);
            if (!MACHINE_SAFE_ID.matcher(value).matches()) { invalid++; invalidIds.add(value); }
        }
        List<String> duplicateIds = new ArrayList<>();
        ids.forEach((id, count) -> { if (count > 1) { duplicateIds.add(id + " x" + count); } });
        duplicates = ids.values().stream().mapToInt(count -> Math.max(0, count - 1)).sum();
        Set<String> knownIds = new LinkedHashSet<>(ids.keySet());
        List<Map<String, String>> brokenReferences = new ArrayList<>();
        for (int index = 0; index < steps.size(); index++) {
            JsonNode step = steps.get(index);
            String source = step.path("aiLocalId").asText("steps[" + index + "]");
            for (JsonNode branch : step.path("branches")) {
                JsonNode target = branch.path("target");
                if (!"step".equals(target.path("type").asText())) continue;
                String targetId = target.path("stepId").isTextual() ? target.path("stepId").asText() : null;
                if (!StringUtils.hasText(targetId) || !knownIds.contains(targetId)) {
                    broken++;
                    brokenReferences.add(Map.of("sourceNodeId", source, "referenceField", "target.stepId", "targetId", String.valueOf(targetId)));
                }
            }
        }
        summary.put("missingIdCount", missing); summary.put("blankIdCount", blank); summary.put("duplicateIdCount", duplicates);
        summary.put("invalidIdCount", invalid); summary.put("brokenReferenceCount", broken);
        detail.put("missingIds", missingIds); detail.put("blankIds", blankIds); detail.put("duplicateIds", duplicateIds);
        detail.put("invalidIds", invalidIds); detail.put("brokenReferences", brokenReferences);
    }

    public void finalResult(String status, String statusSource, int actionCount, int questionCount, int endCount, int branchCount) {
        summary.put("finalStatus", status); summary.put("actionCount", actionCount); summary.put("questionCount", questionCount);
        summary.put("endCount", endCount); summary.put("branchCount", branchCount); summary.put("finalStatusSource", statusSource);
    }

    public void wordResult(
            String status, String statusSource, int actionCount, int questionCount, int endCount, int branchCount,
            int semanticStepCount, int semanticBranchCount, int yesNoDecisionCount, int choiceDecisionCount, int noneDecisionCount,
            int semanticIssueCount, int semanticBlockingIssueCount, int semanticWarningIssueCount, int semanticInfoIssueCount,
            Map<String, Integer> semanticBlockingIssueTypes, int faultDraftReviewCount, Map<String, Integer> faultDraftReviewTypes,
            int canonicalReviewCount
    ) {
        finalResult(status, statusSource, actionCount, questionCount, endCount, branchCount);
        summary.put("semanticStepCount", semanticStepCount); summary.put("semanticBranchCount", semanticBranchCount);
        summary.put("yesNoDecisionCount", yesNoDecisionCount); summary.put("choiceDecisionCount", choiceDecisionCount);
        summary.put("noneDecisionCount", noneDecisionCount); summary.put("semanticIssueCount", semanticIssueCount);
        summary.put("semanticBlockingIssueCount", semanticBlockingIssueCount); summary.put("semanticWarningIssueCount", semanticWarningIssueCount);
        summary.put("semanticInfoIssueCount", semanticInfoIssueCount); summary.put("semanticBlockingIssueTypes", semanticBlockingIssueTypes);
        summary.put("faultDraftReviewCount", faultDraftReviewCount); summary.put("faultDraftReviewTypes", faultDraftReviewTypes);
        summary.put("canonicalReviewCount", canonicalReviewCount);
    }

    public void fail(String stage, Throwable exception) {
        if (summary.get("errorStage") != null) return;
        summary.put("errorStage", stage);
        summary.put("errorType", exception == null ? null : exception.getClass().getSimpleName());
        summary.put("errorMessage", exception == null ? null : compact(exception.getMessage()));
        summary.put("finalStatus", "FAILED");
        if (summary.get("finalStatusSource") == null) {
            summary.put("finalStatusSource", "SEMANTIC_VALIDATION".equals(stage) ? stage : "ERROR_" + stage);
        }
    }

    public void emit(DebugTrace trace, ObjectMapper mapper) {
        if (!enabled) return;
        try { log.info("[AI_TRACE_SUMMARY] {}", mapper.writeValueAsString(summary)); }
        catch (Exception exception) { log.warn("[AI_TRACE_SUMMARY] serialization_failed requestId={}", summary.get("requestId")); }
        if (trace != null) {
            trace.stage(90, "AI_TRACE_SUMMARY");
            trace.json("[AI_TRACE_SUMMARY]", summary, mapper);
            if (rawEnabled) { trace.stage(91, "AI_TRACE_DETAIL"); trace.json("[AI_TRACE_DETAIL]", detail, mapper); }
        }
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte valueByte : digest) result.append(String.format("%02x", valueByte));
            return result.toString();
        } catch (Exception exception) { throw new IllegalStateException("SHA-256 不可用", exception); }
    }

    private static String safe(String value) { return value == null ? "" : value; }
    private static String compact(String value) { if (value == null) return null; String oneLine = value.replaceAll("\\s+", " ").trim(); return oneLine.length() <= 400 ? oneLine : oneLine.substring(0, 400) + "…"; }
}
