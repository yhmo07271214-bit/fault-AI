package com.faultai.service.ai;

import static org.assertj.core.api.Assertions.assertThat;
import com.faultai.dto.vision.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class VisionSemanticDraftValidatorTests {
    private final VisionSemanticDraftValidator validator = new VisionSemanticDraftValidator();

    @Test
    void acceptsMergedActionAndDecisionWithRectangleDecisionEvidence() {
        assertThat(validator.validate(validDraft())).isEmpty();
    }

    @Test
    void rejectsReadyActionOnlyStepSplitFromItsDecision() {
        VisionSourceRegion region = region("R_ACTION");
        VisionSemanticStep actionOnly = new VisionSemanticStep("VS1", null, List.of(action("Action A", "R_ACTION")), decision("none", "R_ACTION"), List.of(), List.of("R_ACTION"));
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft("split", "VS1", List.of(actionOnly), List.of(), List.of(region), List.of(), "READY");

        assertThat(validator.validate(draft)).anyMatch(item -> item.contains("decision.type=none"));
    }

    @Test
    void rejectsReadyControlMarkerModeledAsActionOnlyStepWithoutKeywordRules() {
        VisionSourceRegion region = region("R_CONTROL");
        VisionSemanticStep control = new VisionSemanticStep("VS1", null, List.of(action("control marker", "R_CONTROL")), decision("none", "R_CONTROL"), List.of(), List.of("R_CONTROL"));
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft("control", "VS1", List.of(control), List.of(), List.of(region), List.of(), "READY");

        assertThat(validator.validate(draft)).anyMatch(item -> item.contains("decision.type=none"));
    }

    @Test
    void rejectsReadyStepAndEndThatReuseBusinessEvidence() {
        VisionFaultSemanticDraft base = validDraft();
        VisionProcedureEnd duplicate = new VisionProcedureEnd("VE_Y", "Terminal yes", List.of(action("Terminal yes", "R_ACTION")), List.of("R_ACTION"));
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft(base.documentSummary(), base.entryStepId(), base.steps(),
                List.of(duplicate, base.procedureEnds().get(1)), base.sourceRegions(), base.reviewIssues(), base.status());

        assertThat(validator.validate(draft)).anyMatch(item -> item.contains("复用同一业务 sourceRegion"));
    }

    @Test
    void rejectsMachineUnsafeIds() {
        VisionFaultSemanticDraft base = validDraft();
        VisionSemanticStep invalid = copyWithId(base.steps().get(0), "VS 1");
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft(base.documentSummary(), "VS 1", List.of(invalid), base.procedureEnds(),
                base.sourceRegions(), base.reviewIssues(), base.status());

        assertThat(validator.validate(draft)).anyMatch(item -> item.contains("Step ID 非法"));
    }

    @Test
    void rejectsReadyNonEmptyEndWithoutAction() {
        VisionFaultSemanticDraft base = validDraft();
        VisionProcedureEnd missingAction = new VisionProcedureEnd("VE_Y", "Terminal yes", List.of(), List.of("R_END_Y"));
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft(base.documentSummary(), base.entryStepId(), base.steps(),
                List.of(missingAction, base.procedureEnds().get(1)), base.sourceRegions(), base.reviewIssues(), base.status());

        assertThat(validator.validate(draft)).anyMatch(item -> item.contains("必须保留至少一个 action"));
    }

    @Test
    void rejectsIncompleteYesNoAndUnresolvedReadyTargets() {
        VisionFaultSemanticDraft base = validDraft();
        VisionSemanticStep bad = new VisionSemanticStep("VS1", null, base.steps().get(0).actions(), base.steps().get(0).decision(), List.of(
                new VisionSemanticBranch("unknown", null, null, new VisionBranchTarget("unresolved", null), List.of("R_YES"))), List.of("R_ACTION", "R_DECISION"));
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft(base.documentSummary(), base.entryStepId(), List.of(bad), base.procedureEnds(),
                base.sourceRegions(), base.reviewIssues(), base.status());

        assertThat(validator.validate(draft)).anyMatch(item -> item.contains("一个 yes 和一个 no")).anyMatch(item -> item.contains("unresolved target"));
    }

    @Test
    void allowsFanInToLogicalStep() {
        VisionSemanticStep first = step("VS1", "R1_ACTION", "R1_DECISION", "VS3", "VE1");
        VisionSemanticStep second = step("VS2", "R2_ACTION", "R2_DECISION", "VS3", "VE2");
        VisionSemanticStep third = step("VS3", "R3_ACTION", "R3_DECISION", "VE3", "VE4");
        VisionFaultSemanticDraft draft = new VisionFaultSemanticDraft("fan-in", "VS1", List.of(first, second, third),
                List.of(end("VE1", "R_END_1"), end("VE2", "R_END_2"), end("VE3", "R_END_3"), end("VE4", "R_END_4")),
                regions("R1_ACTION", "R1_DECISION", "R2_ACTION", "R2_DECISION", "R3_ACTION", "R3_DECISION", "R_END_1", "R_END_2", "R_END_3", "R_END_4"), List.of(), "READY");

        assertThat(validator.validate(draft)).isEmpty();
    }

    @Test
    void rejectsReadyCycleButAllowsReviewRequiredCycleWithRequiredIssue() {
        VisionSemanticStep first = step("VS1", "R1_ACTION", "R1_DECISION", "VS2", "VE1");
        VisionSemanticStep second = step("VS2", "R2_ACTION", "R2_DECISION", "VS1", "VE2");
        List<VisionSourceRegion> regions = regions("R1_ACTION", "R1_DECISION", "R2_ACTION", "R2_DECISION", "R_END_1", "R_END_2");
        List<VisionProcedureEnd> ends = List.of(end("VE1", "R_END_1"), end("VE2", "R_END_2"));
        VisionFaultSemanticDraft ready = new VisionFaultSemanticDraft("cycle", "VS1", List.of(first, second), ends, regions, List.of(), "READY");
        VisionFaultSemanticDraft review = new VisionFaultSemanticDraft("cycle", "VS1", List.of(first, second), ends, regions,
                List.of(new VisionReviewIssue("TOPOLOGY_CYCLE_NOT_SUPPORTED", "blocking", "Cycle requires review", List.of())), "REVIEW_REQUIRED");

        assertThat(validator.validate(ready)).anyMatch(item -> item.contains("不允许业务回路"));
        assertThat(validator.validate(review)).isEmpty();
    }

    private VisionFaultSemanticDraft validDraft() {
        VisionSemanticStep step = new VisionSemanticStep("VS1", null, List.of(action("Measure input", "R_ACTION")),
                new VisionSemanticDecision("yesNo", "Input valid?", null, List.of("R_DECISION")), List.of(
                        new VisionSemanticBranch("Yes", "yes", null, new VisionBranchTarget("end", "VE_Y"), List.of("R_YES")),
                        new VisionSemanticBranch("No", "no", null, new VisionBranchTarget("end", "VE_N"), List.of("R_NO"))),
                List.of("R_ACTION", "R_DECISION"));
        return new VisionFaultSemanticDraft("merged", "VS1", List.of(step), List.of(end("VE_Y", "R_END_Y"), end("VE_N", "R_END_N")),
                regions("R_ACTION", "R_DECISION", "R_YES", "R_NO", "R_END_Y", "R_END_N"), List.of(), "READY");
    }

    private VisionSemanticStep step(String id, String actionRegion, String decisionRegion, String yesTarget, String noTarget) {
        return new VisionSemanticStep(id, null, List.of(action("Action " + id, actionRegion)),
                new VisionSemanticDecision("yesNo", "Question " + id + "?", null, List.of(decisionRegion)), List.of(
                        new VisionSemanticBranch("Yes", "yes", null, new VisionBranchTarget(yesTarget.startsWith("VS") ? "step" : "end", yesTarget), List.of()),
                        new VisionSemanticBranch("No", "no", null, new VisionBranchTarget(noTarget.startsWith("VS") ? "step" : "end", noTarget), List.of())),
                List.of(actionRegion, decisionRegion));
    }

    private VisionProcedureEnd end(String id, String regionId) { return new VisionProcedureEnd(id, "Terminal " + id, List.of(action("Terminal " + id, regionId)), List.of(regionId)); }
    private VisionSemanticAction action(String text, String regionId) { return new VisionSemanticAction(text, List.of(regionId)); }
    private VisionSemanticDecision decision(String type, String regionId) { return new VisionSemanticDecision(type, null, null, List.of(regionId)); }
    private VisionSourceRegion region(String id) { return new VisionSourceRegion(id, .1, .1, .2, .1, "node", id, "rectangle"); }
    private List<VisionSourceRegion> regions(String... ids) { return java.util.Arrays.stream(ids).map(this::region).toList(); }
    private VisionSemanticStep copyWithId(VisionSemanticStep step, String id) { return new VisionSemanticStep(id, step.subject(), step.actions(), step.decision(), step.branches(), step.sourceRegions()); }
}
