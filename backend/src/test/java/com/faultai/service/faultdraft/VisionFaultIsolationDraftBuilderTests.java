package com.faultai.service.faultdraft;

import static org.assertj.core.api.Assertions.assertThat;
import com.faultai.dto.vision.*;
import com.faultai.service.ai.VisionSemanticDraftValidator;
import java.util.List;
import org.junit.jupiter.api.Test;

class VisionFaultIsolationDraftBuilderTests {
    private final VisionFaultIsolationDraftBuilder builder = new VisionFaultIsolationDraftBuilder(new VisionSemanticDraftValidator());

    @Test
    void deterministicallyMapsMultipleActionsExplicitEndsAndVisionEvidence() {
        VisionSemanticStep step = new VisionSemanticStep("VS1", "summary", List.of(
                new VisionSemanticAction("Action one", List.of("RA1")), new VisionSemanticAction("Action two", List.of("RA2"))),
                new VisionSemanticDecision("yesNo", "Question?", null, List.of("RQ")), List.of(
                        new VisionSemanticBranch("Yes", "yes", null, new VisionBranchTarget("end", "VE1"), List.of("RY")),
                        new VisionSemanticBranch("No", "no", null, new VisionBranchTarget("end", "VE2"), List.of("RN"))), List.of("RA1", "RA2", "RQ"));
        VisionFaultSemanticDraft vision = new VisionFaultSemanticDraft("Image fault", "VS1", List.of(step), List.of(
                new VisionProcedureEnd("VE1", "Normal", List.of(new VisionSemanticAction("Normal", List.of("RE1"))), List.of("RE1")),
                new VisionProcedureEnd("VE2", "Repair", List.of(new VisionSemanticAction("Repair", List.of("RE2"))), List.of("RE2"))),
                List.of(region("RA1"), region("RA2"), region("RQ"), region("RY"), region("RN"), region("RE1"), region("RE2")), List.of(), "READY");

        var draft = builder.build(vision);

        assertThat(draft.status()).isEqualTo("READY");
        assertThat(draft.entryStepId()).isEqualTo("FSTEP-VS1");
        assertThat(draft.isolationSteps().get(0).actions()).extracting(action -> action.text()).containsExactly("Action one", "Action two");
        assertThat(draft.isolationSteps().get(0).answer().yesAnswer().targetRefId()).isEqualTo("FEND-VE1");
        assertThat(draft.procedureEnds()).extracting(end -> end.id()).containsExactly("FEND-VE1", "FEND-VE2");
        assertThat(draft.isolationSteps().get(0).sourceRefs()).extracting(ref -> ref.cellId()).contains("VISION::RA1", "VISION::RQ");
    }

    private VisionSourceRegion region(String id) { return new VisionSourceRegion(id, .1, .1, .1, .1, "node", id, "rectangle"); }
}
