package com.faultai.dto.semantic;

import java.util.List;

public record SemanticAction(String text, List<Evidence> evidence) {}
