package com.faultai.dto.semantic;

import com.faultai.dto.document.ParsedDocumentResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

public record RecognitionRequest(@NotNull @Valid ParsedDocumentResponse document) {}
