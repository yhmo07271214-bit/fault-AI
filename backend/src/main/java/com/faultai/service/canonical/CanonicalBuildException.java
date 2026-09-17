package com.faultai.service.canonical;

import java.util.List;

public class CanonicalBuildException extends RuntimeException {
    private final List<String> issues;

    public CanonicalBuildException(String message, List<String> issues) {
        super(message);
        this.issues = List.copyOf(issues);
    }

    public List<String> getIssues() { return issues; }
}
