package com.faultai.dto.semantic;

import java.util.List;

/** A decision may contain an actual question, a criterion, or both. */
public record SemanticDecision(String type, String question, String criterion, List<Evidence> evidence) {}
