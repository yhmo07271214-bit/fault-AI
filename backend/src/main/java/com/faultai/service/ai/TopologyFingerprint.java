package com.faultai.service.ai;

import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Compact comparison value for the stable, business-relevant topology only. */
@Component
public class TopologyFingerprint {
    public String create(FaultSemanticDraft draft) {
        if (draft == null || draft.steps() == null) return "";
        List<String> steps = new ArrayList<>();
        for (LogicalStep step : draft.steps()) {
            List<String> branches = step.branches().stream()
                    .map(branch -> "transitionAction=" + (branch.transitionAction() == null ? "0" : "1")
                            + "->" + ("step".equals(branch.target().type()) ? branch.target().stepId() : "END"))
                    .sorted()
                    .toList();
            steps.add(step.id() + "|" + step.decision().type() + "|branches=" + branches.size()
                    + "|" + String.join(",", branches));
        }
        return steps.stream().sorted(Comparator.naturalOrder()).reduce((left, right) -> left + "\n" + right).orElse("");
    }
}
