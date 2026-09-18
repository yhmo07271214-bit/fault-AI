package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record IsolationStepDraft(
        String id,
        String sourceSemanticStepId,
        List<FaultActionDraft> actions,
        FaultQuestionDraft question,
        FaultAnswerDraft answer,
        String reviewStatus,
        List<FaultDraftReviewIssue> reviewIssues,
        List<Evidence> sourceRefs
) {}
