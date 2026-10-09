package com.faultai.dto.semantic.ai;

import java.util.List;

public record AiSemanticDecision(String type, String question, String criterion, List<String> cellIds) {}
