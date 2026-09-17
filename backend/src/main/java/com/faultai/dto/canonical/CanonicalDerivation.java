package com.faultai.dto.canonical;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record CanonicalDerivation(
        String type,
        String baseStepId,
        String sourceBranchId,
        String transitionAction,
        List<Evidence> sourceRefs
) {}
