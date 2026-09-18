package com.faultai.controller;

import static org.assertj.core.api.Assertions.assertThat;
import com.faultai.service.ai.InvalidSemanticDraftException;
import com.faultai.service.ai.InvalidVisionSemanticDraftException;
import java.util.List;
import org.junit.jupiter.api.Test;

class ApiExceptionHandlerTests {
    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void keepsNullRawResponseInsteadOfThrowingAnotherException() {
        var response = handler.invalidSemanticDraft(new InvalidSemanticDraftException("failed", null, List.of("reason"), null));
        assertThat(response).containsEntry("message", "failed").containsEntry("rawModelResponse", null);
    }

    @Test
    void appliesSameNullSafeResponseToVisionFailure() {
        var response = handler.invalidVisionSemanticDraft(new InvalidVisionSemanticDraftException("vision failed", null, List.of("reason"), null));
        assertThat(response).containsEntry("message", "vision failed").containsEntry("rawModelResponse", null);
    }
}
