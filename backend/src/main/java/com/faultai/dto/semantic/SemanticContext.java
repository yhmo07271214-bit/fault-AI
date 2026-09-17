package com.faultai.dto.semantic;

import java.util.List;

/** Evidence-backed supplemental information that does not belong to the core action model. */
public record SemanticContext(String role, String text, List<Evidence> evidence) {}
