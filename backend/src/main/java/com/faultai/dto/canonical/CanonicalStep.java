package com.faultai.dto.canonical;

import com.faultai.dto.semantic.Evidence;
import java.util.List;
import com.faultai.dto.semantic.SemanticIssueSummary;

public record CanonicalStep(
        String id,
        String sourceLogicalStepId,
        boolean derived,
        CanonicalDerivation derivation,
        CanonicalAction action,
        CanonicalDecision decision,
        List<CanonicalBranch> branches,
        List<Evidence> sourceRefs,
        Double confidence,
        String reviewStatus,
        List<SemanticIssueSummary> reviewIssues
) {}
