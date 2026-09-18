package com.faultai.dto.semantic;

/** Debug-only timings for one /api/ai/recognize request; never part of Fault business data. */
public record RecognitionTiming(
        long totalBackendMs,
        long inputPreparationMs,
        long promptBuildMs,
        long aiProviderTotalMs,
        long aiResponseParseMs,
        long semanticStableIdMs,
        long semanticValidationMs,
        long faultDraftBuildMs,
        long canonicalBuildMs,
        long responseBuildMs,
        long localProcessingAfterAiMs,
        double aiProviderRatio
) {}
