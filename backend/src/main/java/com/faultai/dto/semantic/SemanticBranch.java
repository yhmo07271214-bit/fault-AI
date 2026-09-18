package com.faultai.dto.semantic;

import java.util.List;

public record SemanticBranch(
        String condition,
        String answerRole,
        SemanticAction transitionAction,
        BranchTarget target,
        List<Evidence> evidence,
        Double confidence,
        List<SemanticIssue> issues
) {
    /** Compatibility constructor for callers created before answerRole was introduced. */
    public SemanticBranch(
            String condition,
            SemanticAction transitionAction,
            BranchTarget target,
            List<Evidence> evidence,
            Double confidence,
            List<SemanticIssue> issues
    ) {
        this(condition, null, transitionAction, target, evidence, confidence, issues);
    }
}
