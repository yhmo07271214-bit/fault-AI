package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record IsolationProcedureEndDraft(
        String id,
        String sourceSemanticStepId,
        Integer sourceBranchIndex,
        String heading,
        List<FaultActionDraft> actions,
        List<Evidence> sourceRefs
) {}
