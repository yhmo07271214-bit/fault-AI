package com.faultai.service.debug;

import com.faultai.dto.semantic.RecognitionTiming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Mutable request-scoped collector. It records observability only, not business decisions. */
public final class RecognitionTimingCollector {
    private static final Logger log = LoggerFactory.getLogger(RecognitionTimingCollector.class);
    private final String requestId;
    private final DebugTrace trace;
    private final long startedAt = System.nanoTime();
    private long inputPreparationMs;
    private long promptBuildMs;
    private long aiProviderTotalMs;
    private long aiResponseParseMs;
    private long semanticStableIdMs;
    private long semanticValidationMs;
    private long faultDraftBuildMs;
    private long canonicalBuildMs;
    private long responseBuildMs;
    private long aiCallStartNanos = -1;
    private long aiCallEndNanos = -1;

    public RecognitionTimingCollector(String requestId, DebugTrace trace) {
        this.requestId = requestId;
        this.trace = trace;
        log("REQUEST_RECEIVED", 0);
    }
    public void inputPreparation(long value) { inputPreparationMs = value; log("INPUT_PREPARATION", value); }
    public void promptBuild(long value) { promptBuildMs = value; log("PROMPT_BUILD", value); }
    public void aiCallStart() { aiCallStartNanos = System.nanoTime(); log("AI_CALL_START", 0); }
    public void aiCallEnd() {
        aiCallEndNanos = System.nanoTime();
        aiProviderTotalMs = elapsed(aiCallStartNanos, aiCallEndNanos);
        log("AI_CALL_END", aiProviderTotalMs); log("AI_PROVIDER", aiProviderTotalMs); log("AI_RETURNED_LOCAL_PROCESSING_START", 0);
    }
    public void aiResponseParse(long value) { aiResponseParseMs += value; log("AI_RESPONSE_PARSE", value); }
    public void semanticExpand(long value) { log("SEMANTIC_EXPAND", value); }
    public void semanticStableId(long value) { semanticStableIdMs = value; log("SEMANTIC_STABLE_ID", value); }
    public void semanticValidation(long value) { semanticValidationMs = value; log("SEMANTIC_VALIDATION", value); }
    public void faultDraftBuild(long value) { faultDraftBuildMs = value; log("FAULT_DRAFT_BUILD", value); }
    public void canonicalBuild(long value) { canonicalBuildMs = value; log("CANONICAL_BUILD", value); }
    public void responseBuild(long value) { responseBuildMs = value; log("RESPONSE_BUILD", value); }
    public RecognitionTiming snapshot() {
        long total = elapsed(startedAt, System.nanoTime());
        long localAfterAi = aiCallEndNanos < 0 ? 0 : elapsed(aiCallEndNanos, System.nanoTime());
        log("LOCAL_AFTER_AI_TOTAL", localAfterAi); log("RECOGNITION_RESPONSE_READY", total); log("RECOGNITION_BACKEND_TOTAL", total);
        return new RecognitionTiming(total, inputPreparationMs, promptBuildMs, aiProviderTotalMs, aiResponseParseMs,
                semanticStableIdMs, semanticValidationMs, faultDraftBuildMs, canonicalBuildMs, responseBuildMs,
                localAfterAi, total == 0 ? 0 : (double) aiProviderTotalMs / total);
    }
    private void log(String stage, long elapsedMs) {
        String message = "PERF|requestId=" + requestId + "|stage=" + stage + "|elapsedMs=" + elapsedMs;
        log.info(message);
        if (trace != null) trace.line(message);
    }
    private static long elapsed(long start, long end) { return start < 0 ? 0 : Math.max(0, (end - start) / 1_000_000); }
}
