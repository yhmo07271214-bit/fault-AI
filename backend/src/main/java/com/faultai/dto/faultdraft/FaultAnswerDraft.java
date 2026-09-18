package com.faultai.dto.faultdraft;

import java.util.List;

/** type is YES_NO or CHOICES. Exactly one answer representation is populated. */
public record FaultAnswerDraft(
        String type,
        FaultAnswerLinkDraft yesAnswer,
        FaultAnswerLinkDraft noAnswer,
        List<FaultAnswerLinkDraft> choices
) {}
