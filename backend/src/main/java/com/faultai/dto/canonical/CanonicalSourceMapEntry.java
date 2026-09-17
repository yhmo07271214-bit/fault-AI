package com.faultai.dto.canonical;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record CanonicalSourceMapEntry(
        String canonicalId,
        String sourceLogicalStepId,
        String sourceBranchId,
        List<Evidence> sourceRefs
) {}
