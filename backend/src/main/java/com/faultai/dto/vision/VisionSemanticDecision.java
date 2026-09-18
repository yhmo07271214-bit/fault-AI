package com.faultai.dto.vision;
import java.util.List;
public record VisionSemanticDecision(String type, String question, String criterion, List<String> sourceRegions) {}
