package com.faultai.service.ai;

import static org.assertj.core.api.Assertions.assertThat;
import com.faultai.dto.vision.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class VisionSemanticDraftValidatorTests {
    private final VisionSemanticDraftValidator validator = new VisionSemanticDraftValidator();

    @Test
    void acceptsCyclesAndFanInWithoutUsingShapeAsBusinessLogic() {
        VisionSourceRegion region = new VisionSourceRegion("R1", .1, .1, .2, .1, "node", "Measure signal", "rectangle");
        VisionSemanticAction action = new VisionSemanticAction("Measure signal", List.of("R1"));
        VisionSemanticDecision decision = new VisionSemanticDecision("yesNo", "Signal valid?", null, List.of("R1"));
        VisionSemanticStep first = new VisionSemanticStep("VS1", null, List.of(action), decision, List.of(
                new VisionSemanticBranch("No", "no", null, new VisionBranchTarget("step", "VS2"), List.of("R1"))), List.of("R1"));
        VisionSemanticStep second = new VisionSemanticStep("VS2", null, List.of(action), new VisionSemanticDecision("none", null, null, List.of("R1")), List.of(
                new VisionSemanticBranch("retry", null, null, new VisionBranchTarget("step", "VS1"), List.of("R1"))), List.of("R1"));
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft("cycle", "VS1", List.of(first, second), List.of(), List.of(region), List.of(), "READY");
        assertThat(validator.validate(draft)).isEmpty();
    }

    @Test
    void rejectsBrokenReferencesAndOutOfRangeEvidence() {
        VisionSourceRegion region = new VisionSourceRegion("R1", .9, .9, .2, .1, "node", "text", null);
        VisionSemanticStep step = new VisionSemanticStep("VS1", null, List.of(), new VisionSemanticDecision("none", null, null, List.of("MISSING")), List.of(
                new VisionSemanticBranch(null, null, null, new VisionBranchTarget("step", "VS404"), List.of())), List.of());
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft("bad", "VS1", List.of(step), List.of(), List.of(region), List.of(), "READY");
        assertThat(validator.validate(draft)).anyMatch(item -> item.contains("VS404")).anyMatch(item -> item.contains("0~1")).anyMatch(item -> item.contains("MISSING"));
    }
}
