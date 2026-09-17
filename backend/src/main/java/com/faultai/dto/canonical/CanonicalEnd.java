package com.faultai.dto.canonical;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record CanonicalEnd(
        String id,
        String actionText,
        List<CanonicalComponent> components,
        String sourceBranchId,
        List<Evidence> sourceRefs
) {}
