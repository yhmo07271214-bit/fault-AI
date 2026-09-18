package com.faultai.dto.vision;
import java.util.List;
public record VisionSemanticStep(String id, String subject, List<VisionSemanticAction> actions,
                                 VisionSemanticDecision decision, List<VisionSemanticBranch> branches,
                                 List<String> sourceRegions) {}
