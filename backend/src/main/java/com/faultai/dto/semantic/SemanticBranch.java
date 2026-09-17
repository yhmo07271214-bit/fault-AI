package com.faultai.dto.semantic;

import java.util.List;

public record SemanticBranch(
        String condition,
        SemanticAction transitionAction,
        BranchTarget target,
        List<Evidence> evidence,
        Double confidence,
        List<SemanticIssue> issues
) {}
