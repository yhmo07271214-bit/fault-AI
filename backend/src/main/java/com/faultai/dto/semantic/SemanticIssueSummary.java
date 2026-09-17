package com.faultai.dto.semantic;

import java.util.List;

/** Issue preserved with its Semantic Draft location for UI gating and source highlighting. */
public record SemanticIssueSummary(
        String code,
        String severity,
        String message,
        String stepId,
        Integer branchIndex,
        List<Evidence> sourceRefs
) {}
