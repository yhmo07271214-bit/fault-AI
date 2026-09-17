package com.faultai.dto.semantic;

import com.faultai.dto.canonical.CanonicalFaultFlow;
import java.util.List;

public record RecognitionResponse(
        FaultSemanticDraft draft,
        String usedInputMode,
        String inputModeNote,
        String rawModelResponse,
        String semanticTopologyFingerprint,
        String semanticStatus,
        CanonicalFaultFlow canonicalFlow,
        String canonicalStatus,
        List<String> canonicalIssues,
        List<SemanticIssueSummary> semanticIssues,
        String requestId,
        String debugLogFileName
) {}
