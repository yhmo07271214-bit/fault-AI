package com.faultai.dto.vision;
import java.util.List;
public record VisionProcedureEnd(String id, String text, List<VisionSemanticAction> actions, List<String> sourceRegions) {}
