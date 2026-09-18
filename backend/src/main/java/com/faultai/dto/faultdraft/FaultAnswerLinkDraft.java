package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

/** targetType is STEP, END, or UNRESOLVED. */
public record FaultAnswerLinkDraft(
        String sourceCondition,
        String targetRefId,
        String targetType,
        List<String> candidateStepIds,
        String reviewStatus,
        List<FaultDraftReviewIssue> reviewIssues,
        List<Evidence> sourceRefs
) {}
