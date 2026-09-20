package com.faultai.dto.vision;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.semantic.RecognitionTiming;
public record VisionRecognitionResponse(String requestId, String sourceType, VisionFaultSemanticDraft visionSemantic,
                                        FaultIsolationDraft faultIsolationDraft, String outputMode, String rawModelResponse, String debugLogFileName,
                                        RecognitionTiming timing) {}
