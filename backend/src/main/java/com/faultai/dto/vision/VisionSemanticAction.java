package com.faultai.dto.vision;
import java.util.List;
public record VisionSemanticAction(String text, List<String> sourceRegions) {}
