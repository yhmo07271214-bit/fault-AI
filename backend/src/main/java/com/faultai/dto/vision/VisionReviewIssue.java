package com.faultai.dto.vision;
import java.util.List;
public record VisionReviewIssue(String code, String severity, String message, List<String> sourceRegions) {}
