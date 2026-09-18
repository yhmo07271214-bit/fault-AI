package com.faultai.dto.vision;
import java.util.List;
public record VisionSemanticBranch(String condition, String answerRole, VisionSemanticAction transitionAction,
                                   VisionBranchTarget target, List<String> sourceRegions) {}
