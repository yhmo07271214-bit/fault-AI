package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

/** A human-review item; it is not a structural build failure. */
public record FaultDraftReviewIssue(
        String code,
        String message,
        String sourceSemanticStepId,
        Integer branchIndex,
        List<Evidence> sourceRefs,
        String relatedText,
        List<String> candidateTargetIds
) {}
