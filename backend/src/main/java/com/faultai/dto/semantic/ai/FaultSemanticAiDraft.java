package com.faultai.dto.semantic.ai;

import com.faultai.dto.semantic.DocumentSummary;
import java.util.List;

/** Minimal model output, before source evidence and local references are expanded. */
public record FaultSemanticAiDraft(DocumentSummary documentSummary, List<AiSemanticStep> steps) {}
