package com.faultai.dto.vision;
import java.util.List;

/** Image-native semantic layer. It is intentionally not mapped to FaultIsolationDraft in Batch 1. */
public record VisionFaultSemanticDraft(String documentSummary, String entryStepId, List<VisionSemanticStep> steps,
                                       List<VisionProcedureEnd> procedureEnds, List<VisionSourceRegion> sourceRegions,
                                       List<VisionReviewIssue> reviewIssues, String status) {}
