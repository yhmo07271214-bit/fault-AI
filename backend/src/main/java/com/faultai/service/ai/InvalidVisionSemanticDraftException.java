package com.faultai.service.ai;
import java.util.List;
public class InvalidVisionSemanticDraftException extends RuntimeException {
    private final String rawModelResponse; private final List<String> issues;
    public InvalidVisionSemanticDraftException(String message, String rawModelResponse, List<String> issues, Throwable cause) { super(message, cause); this.rawModelResponse = rawModelResponse; this.issues = List.copyOf(issues); }
    public String getRawModelResponse() { return rawModelResponse; } public List<String> getIssues() { return issues; }
}
