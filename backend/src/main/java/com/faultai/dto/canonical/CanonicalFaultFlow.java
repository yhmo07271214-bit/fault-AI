package com.faultai.dto.canonical;

import com.faultai.dto.semantic.DocumentSummary;
import java.util.List;
import com.faultai.dto.semantic.SemanticIssueSummary;

public record CanonicalFaultFlow(
        DocumentSummary documentSummary,
        String entryStepId,
        List<CanonicalStep> steps,
        List<CanonicalEnd> ends,
        List<String> issues,
        List<CanonicalSourceMapEntry> sourceMap,
        String fingerprint,
        String status,
        List<SemanticIssueSummary> reviewIssues
) {}
