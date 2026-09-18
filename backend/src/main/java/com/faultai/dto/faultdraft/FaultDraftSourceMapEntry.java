package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record FaultDraftSourceMapEntry(
        String faultDraftId,
        String sourceSemanticStepId,
        Integer sourceBranchIndex,
        List<Evidence> sourceRefs
) {}
