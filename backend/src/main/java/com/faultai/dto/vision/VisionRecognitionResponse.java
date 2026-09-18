package com.faultai.dto.vision;
import com.faultai.dto.semantic.RecognitionTiming;
public record VisionRecognitionResponse(String requestId, String sourceType, VisionFaultSemanticDraft visionSemantic,
                                        String outputMode, String rawModelResponse, String debugLogFileName,
                                        RecognitionTiming timing) {}
