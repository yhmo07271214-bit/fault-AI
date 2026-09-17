package com.faultai.dto.semantic;

public record RecognitionResponse(
        FaultSemanticDraft draft,
        String usedInputMode,
        String inputModeNote,
        String rawModelResponse,
        String semanticTopologyFingerprint
) {}
