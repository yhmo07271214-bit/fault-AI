package com.faultai.service.ai;

import java.util.List;

/** Failure to mechanically expand a minimal AI draft. */
public class InvalidSemanticAiDraftException extends RuntimeException {
    private final List<String> errors;

    public InvalidSemanticAiDraftException(String error) {
        super(error);
        this.errors = List.of(error);
    }

    public List<String> errors() { return errors; }
}
