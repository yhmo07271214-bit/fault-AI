package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

/** sourceType is EXPLICIT_QUESTION, CRITERION, or MISSING. */
public record FaultQuestionDraft(String text, String sourceType, List<Evidence> sourceRefs) {}
