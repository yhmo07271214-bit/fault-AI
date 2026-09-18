package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

/** Semantic content retained for editor review when it has no direct XSD component mapping. */
public record FaultUnmappedItem(
        String type,
        String sourceSemanticStepId,
        String text,
        List<Evidence> sourceRefs
) {}
