package com.faultai.dto.canonical;

import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.semantic.FaultSemanticDraft;
import jakarta.validation.constraints.NotNull;

public record CanonicalBuildRequest(@NotNull FaultSemanticDraft draft, @NotNull ParsedDocumentResponse document) {}
