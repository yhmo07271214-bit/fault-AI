package com.faultai.service.faultdraft;

import java.util.List;

/** Only structural Semantic errors prevent an editable fault draft from being emitted. */
public class FaultIsolationDraftBuildException extends RuntimeException {
    private final List<String> issues;

    public FaultIsolationDraftBuildException(String message, List<String> issues) {
        super(message);
        this.issues = List.copyOf(issues);
    }

    public List<String> getIssues() { return issues; }
}
