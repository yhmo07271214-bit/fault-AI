package com.faultai.dto.semantic;

import java.util.List;

/** AI-produced, evidence-backed draft. It is not a Canonical Flow or final XML model. */
public record FaultSemanticDraft(DocumentSummary documentSummary, List<LogicalStep> steps, List<SemanticIssue> issues) {}
