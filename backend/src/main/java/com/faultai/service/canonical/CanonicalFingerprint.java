package com.faultai.service.canonical;

import com.faultai.dto.canonical.CanonicalEnd;
import com.faultai.dto.canonical.CanonicalStep;
import java.util.List;

final class CanonicalFingerprint {
    private CanonicalFingerprint() {}

    static String create(String entryStepId, List<CanonicalStep> steps, List<CanonicalEnd> ends) {
        String stepPart = steps.stream().map(step -> step.id() + "|" + (step.derived() ? "derived" : "base")
                        + "|" + step.decision().type() + "|" + step.branches().stream()
                        .map(branch -> branch.condition() + "->" + branch.target().type() + ":" + branch.target().id())
                        .reduce((left, right) -> left + "," + right).orElse(""))
                .reduce((left, right) -> left + "\n" + right).orElse("");
        String endPart = ends.stream().map(CanonicalEnd::id).reduce((left, right) -> left + "," + right).orElse("");
        return "entry=" + entryStepId + "\nsteps=" + stepPart + "\nends=" + endPart;
    }
}
