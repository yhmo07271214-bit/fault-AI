package com.faultai.dto.semantic;

import java.util.List;

public record LogicalStep(
        String id,
        String aiLocalId,
        String sourceStepLabel,
        SemanticSubject subject,
        SemanticAction action,
        SemanticDecision decision,
        List<SemanticBranch> branches,
        List<SemanticContext> context,
        Double confidence,
        List<SemanticIssue> issues
) {}
