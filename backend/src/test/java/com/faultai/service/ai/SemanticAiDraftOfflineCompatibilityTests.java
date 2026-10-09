package com.faultai.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.document.TableRow;
import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticAction;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.dto.semantic.SemanticDecision;
import com.faultai.dto.semantic.SemanticSubject;
import com.faultai.dto.semantic.ai.FaultSemanticAiDraft;
import com.faultai.service.canonical.CanonicalFaultFlowBuilder;
import com.faultai.service.canonical.CanonicalFaultFlowValidator;
import com.faultai.service.faultdraft.FaultIsolationDraftBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Replays the historical 01/04/06 outputs without any provider call. */
class SemanticAiDraftOfflineCompatibilityTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final SemanticDraftExpander expander = new SemanticDraftExpander();
    private final StableStepIdNormalizer normalizer = new StableStepIdNormalizer();
    private final SemanticDraftValidator validator = new SemanticDraftValidator();
    private final FaultIsolationDraftBuilder faultBuilder = new FaultIsolationDraftBuilder(validator);
    private final CanonicalFaultFlowBuilder canonicalBuilder = new CanonicalFaultFlowBuilder(validator, new CanonicalFaultFlowValidator());

    @Test void case01_shouldRemainBusinessEquivalent() throws IOException { verifyCase("01", "READY", "READY"); }
    @Test void case04_shouldRemainBusinessEquivalent() throws IOException { verifyCase("04", "READY", "READY"); }
    @Test void case06_shouldRemainBusinessEquivalent() throws IOException { verifyCase("06", "REVIEW_REQUIRED", "READY"); }

    private void verifyCase(String caseId, String expectedFaultStatus, String expectedCanonicalStatus) throws IOException {
        ParsedDocumentResponse document = load(caseId, "parsed-document", ParsedDocumentResponse.class);
        FaultSemanticAiDraft minimal = load(caseId, "minimal-ai-draft", FaultSemanticAiDraft.class);
        FaultSemanticDraft oldSemantic = load(caseId, "baseline-semantic", FaultSemanticDraft.class);
        FaultSemanticDraft oldStable = load(caseId, "baseline-stable-semantic", FaultSemanticDraft.class);
        JsonNode oldFault = loadTree(caseId, "baseline-fault-draft");
        JsonNode oldCanonical = loadTree(caseId, "baseline-canonical");

        FaultSemanticDraft expanded = expander.expand(minimal, document);
        assertSemanticEquivalent(caseId, oldSemantic, expanded, document);
        assertCaseSpecificSemantics(caseId, minimal, expanded);
        FaultSemanticDraft stable = normalizer.normalize(expanded, "{}");
        assertStableEquivalent(caseId, oldStable, stable);

        var oldValidation = validator.validate(oldStable, document);
        var validation = validator.validate(stable, document);
        assertThat(validation.errors()).as(caseId + " validator structure errors").isEmpty();
        assertThat(validation.issueSummaries()).as(caseId + " new unrelated blocking issues")
                .filteredOn(issue -> "blocking".equals(issue.severity()))
                .allMatch(issue -> oldValidation.issueSummaries().stream().anyMatch(previous -> previous.code().equals(issue.code())));
        if (caseId.equals("01")) {
            assertThat(oldValidation.issueSummaries()).extracting(issue -> issue.code()).contains("BRANCH_CONDITION_MISSING");
            assertThat(validation.issueSummaries()).extracting(issue -> issue.code()).doesNotContain("BRANCH_CONDITION_MISSING");
        } else if (caseId.equals("04")) {
            assertThat(oldValidation.issueSummaries()).extracting(issue -> issue.code()).contains("UNCLASSIFIED_SEMANTIC_ISSUE");
            assertThat(validation.issueSummaries()).extracting(issue -> issue.code()).doesNotContain("UNCLASSIFIED_SEMANTIC_ISSUE");
        }

        JsonNode fault = mapper.valueToTree(faultBuilder.build(stable, document));
        JsonNode canonical = mapper.valueToTree(canonicalBuilder.build(stable, document));
        assertThat(businessProjection(oldFault, caseId.equals("01"))).as(caseId + " fault draft business topology")
                .isEqualTo(businessProjection(fault, false));
        assertThat(businessProjection(oldCanonical, caseId.equals("01"))).as(caseId + " canonical business topology")
                .isEqualTo(businessProjection(canonical, false));
        assertThat(fault.path("status").asText()).as(caseId + " fault status").isEqualTo(expectedFaultStatus);
        assertThat(canonical.path("status").asText()).as(caseId + " canonical status").isEqualTo(expectedCanonicalStatus);
        assertThat(oldFault.path("status").asText()).as(caseId + " historical fault status").isEqualTo("REVIEW_REQUIRED");
        assertThat(oldCanonical.path("status").asText()).as(caseId + " historical canonical status")
                .isEqualTo(caseId.equals("06") ? "READY" : "REVIEW_REQUIRED");
        if (caseId.equals("06")) {
            assertThat(reviewProjection(fault.path("reviewIssues"))).as(caseId + " fault review items")
                    .isEqualTo(reviewProjection(oldFault.path("reviewIssues")));
            assertThat(canonical.path("steps")).as(caseId + " derived canonical steps")
                    .hasSameSizeAs(oldCanonical.path("steps"));
            assertThat(canonical.path("steps").findValuesAsText("derived")).as(caseId + " derived step flags")
                    .contains("true");
        } else {
            assertThat(fault.path("reviewIssues")).as(caseId + " removed historical review items").isEmpty();
            assertThat(canonical.path("reviewIssues")).as(caseId + " removed historical review items").isEmpty();
        }
        long blocking = validation.issueSummaries().stream().filter(issue -> "blocking".equals(issue.severity())).count();
        long warning = validation.issueSummaries().stream().filter(issue -> "warning".equals(issue.severity())).count();
        System.out.printf("Case %s: expand, evidence, stable ID, validator, fault, canonical topology PASS; "
                        + "validator blocking=%d warning=%d; fault/canonical=%s/%s%n",
                caseId, blocking, warning, fault.path("status").asText(), canonical.path("status").asText());
    }

    private JsonNode reviewProjection(JsonNode issues) {
        JsonNode copy = issues.deepCopy();
        for (JsonNode issue : copy) if (issue instanceof ObjectNode object) object.remove(Set.of("message", "sourceRefs"));
        return copy;
    }

    private void assertCaseSpecificSemantics(String caseId, FaultSemanticAiDraft minimal, FaultSemanticDraft expanded) {
        if (caseId.equals("01")) {
            assertThat(expanded.steps()).extracting(step -> step.decision().type()).containsOnly("yesNo");
            assertThat(expanded.steps().get(0).branches()).extracting(SemanticBranch::condition).containsExactly("是", "否");
        } else if (caseId.equals("04")) {
            assertThat(expanded.steps().get(3).decision().type()).isEqualTo("choice");
            assertThat(expanded.steps().get(3).branches()).extracting(SemanticBranch::answerRole).containsOnlyNulls();
            assertThat(minimal.steps()).allMatch(step -> step.reviewFlags().isEmpty()
                    && step.branches().stream().allMatch(branch -> branch.reviewFlags().isEmpty()));
        } else {
            assertThat(minimal.steps().stream().flatMap(step -> step.branches().stream())
                    .filter(branch -> branch.transitionAction() != null)).hasSize(2);
            assertThat(expanded.steps().stream().flatMap(step -> step.branches().stream())
                    .filter(branch -> branch.transitionAction() != null)).hasSize(2);
        }
    }

    private void assertSemanticEquivalent(String caseId, FaultSemanticDraft oldDraft, FaultSemanticDraft expanded,
                                          ParsedDocumentResponse document) {
        assertThat(expanded.documentSummary()).as(caseId + " documentSummary").isEqualTo(oldDraft.documentSummary());
        assertThat(expanded.steps()).as(caseId + " step count").hasSameSizeAs(oldDraft.steps());
        Map<String, String> newLocalIds = new HashMap<>();
        for (int index = 0; index < oldDraft.steps().size(); index++)
            newLocalIds.put(oldDraft.steps().get(index).aiLocalId(), "S" + (index + 1));
        Map<String, String> cells = cellTexts(document);
        for (int index = 0; index < oldDraft.steps().size(); index++) {
            LogicalStep oldStep = oldDraft.steps().get(index);
            LogicalStep actual = expanded.steps().get(index);
            String location = caseId + " step[" + index + "]";
            assertThat(actual.id()).as(location + " id before normalize").isNull();
            assertThat(actual.aiLocalId()).as(location + " aiLocalId").isEqualTo(newLocalIds.get(oldStep.aiLocalId()));
            compareText(location + " subject", oldStep.subject(), actual.subject(), cells);
            compareText(location + " action", oldStep.action(), actual.action(), cells);
            compareDecision(location + " decision", oldStep.decision(), actual.decision(), cells);
            assertThat(actual.branches()).as(location + " branch count").hasSameSizeAs(oldStep.branches());
            for (int branchIndex = 0; branchIndex < oldStep.branches().size(); branchIndex++) {
                SemanticBranch oldBranch = oldStep.branches().get(branchIndex);
                SemanticBranch branch = actual.branches().get(branchIndex);
                String branchLocation = location + " branch[" + branchIndex + "]";
                String condition = oldBranch.condition();
                if ((condition == null || condition.isBlank()) && "yesNo".equals(oldStep.decision().type()))
                    condition = "yes".equals(oldBranch.answerRole()) ? "是" : "否";
                assertThat(branch.condition()).as(branchLocation + " condition").isEqualTo(condition);
                assertThat(branch.answerRole()).as(branchLocation + " answerRole").isEqualTo(oldBranch.answerRole());
                compareText(branchLocation + " transitionAction", oldBranch.transitionAction(), branch.transitionAction(), cells);
                compareEvidence(branchLocation + " evidence", oldBranch.evidence(), branch.evidence(), cells);
                compareTarget(branchLocation, oldBranch.target(), branch.target(), newLocalIds);
            }
        }
    }

    private void compareText(String location, SemanticSubject oldText, SemanticSubject actual, Map<String, String> cells) {
        if (oldText == null) { assertThat(actual).as(location).isNull(); return; }
        assertThat(actual).as(location).isNotNull();
        assertThat(actual.text()).as(location + " text").isEqualTo(oldText.text());
        compareEvidence(location, oldText.evidence(), actual.evidence(), cells);
    }

    private void compareText(String location, SemanticAction oldText, SemanticAction actual, Map<String, String> cells) {
        if (oldText == null) { assertThat(actual).as(location).isNull(); return; }
        assertThat(actual).as(location).isNotNull();
        assertThat(actual.text()).as(location + " text").isEqualTo(oldText.text());
        compareEvidence(location, oldText.evidence(), actual.evidence(), cells);
    }

    private void compareDecision(String location, SemanticDecision oldDecision, SemanticDecision actual, Map<String, String> cells) {
        assertThat(actual.type()).as(location + " type").isEqualTo(oldDecision.type());
        assertThat(actual.question()).as(location + " question").isEqualTo(oldDecision.question());
        assertThat(actual.criterion()).as(location + " criterion").isEqualTo(oldDecision.criterion());
        compareEvidence(location, oldDecision.evidence(), actual.evidence(), cells);
    }

    private void compareTarget(String location, BranchTarget oldTarget, BranchTarget actual, Map<String, String> newLocalIds) {
        assertThat(actual.type()).as(location + " target.type").isEqualTo(oldTarget.type());
        assertThat(actual.stepId()).as(location + " target.stepId")
                .isEqualTo(oldTarget.stepId() == null ? null : newLocalIds.get(oldTarget.stepId()));
        assertThat(actual.text()).as(location + " target.text").isEqualTo(oldTarget.text());
        assertThat(actual.candidateStepIds()).as(location + " target.candidates")
                .containsExactlyElementsOf(oldTarget.candidateStepIds().stream().map(newLocalIds::get).toList());
    }

    private void compareEvidence(String location, List<Evidence> oldEvidence, List<Evidence> actual, Map<String, String> cells) {
        assertThat(actual).extracting(Evidence::cellId).as(location + " cellIds")
                .containsExactlyElementsOf(oldEvidence.stream().map(Evidence::cellId).distinct().toList());
        for (Evidence evidence : actual)
            assertThat(evidence.sourceText()).as(location + " sourceText for " + evidence.cellId())
                    .isEqualTo(cells.get(evidence.cellId()));
    }

    private void assertStableEquivalent(String caseId, FaultSemanticDraft oldStable, FaultSemanticDraft stable) {
        assertThat(stable.steps()).extracting(LogicalStep::id).as(caseId + " stable IDs")
                .containsExactlyElementsOf(oldStable.steps().stream().map(LogicalStep::id).toList());
        for (int index = 0; index < stable.steps().size(); index++) {
            LogicalStep actual = stable.steps().get(index);
            LogicalStep expected = oldStable.steps().get(index);
            assertThat(actual.action().evidence()).as(caseId + " stable action evidence").isNotEmpty();
            for (int branchIndex = 0; branchIndex < actual.branches().size(); branchIndex++) {
                BranchTarget target = actual.branches().get(branchIndex).target();
                BranchTarget oldTarget = expected.branches().get(branchIndex).target();
                String location = caseId + " stable step[" + index + "] branch[" + branchIndex + "]";
                assertThat(target.stepId()).as(location + " target").isEqualTo(oldTarget.stepId());
                assertThat(target.candidateStepIds()).as(location + " candidates").isEqualTo(oldTarget.candidateStepIds());
            }
        }
    }

    private Map<String, String> cellTexts(ParsedDocumentResponse document) {
        Map<String, String> cells = new HashMap<>();
        for (DocumentBlock block : document.blocks()) if (block instanceof TableBlock table)
            for (TableRow row : table.rows()) for (TableCell cell : row.cells()) cells.put(cell.cellId(), cell.text());
        return cells;
    }

    private JsonNode businessProjection(JsonNode original, boolean normalizeHistoricalYesNoConditions) {
        JsonNode copy = original.deepCopy();
        if (normalizeHistoricalYesNoConditions) fillHistoricalYesNoConditions(copy);
        stripNonBusinessFields(copy);
        return copy;
    }

    private void fillHistoricalYesNoConditions(JsonNode root) {
        for (JsonNode step : root.path("isolationSteps")) {
            JsonNode answer = step.path("answer");
            if (!"YES_NO".equals(answer.path("type").asText())) continue;
            for (String role : List.of("yesAnswer", "noAnswer")) {
                JsonNode link = answer.path(role);
                if (link instanceof ObjectNode object && link.path("sourceCondition").isNull())
                    object.put("sourceCondition", role.equals("yesAnswer") ? "是" : "否");
            }
        }
        for (JsonNode step : root.path("steps")) {
            if (!"yesNo".equals(step.path("decision").path("type").asText())) continue;
            JsonNode branches = step.path("branches");
            for (int index = 0; index < branches.size(); index++) {
                JsonNode branch = branches.get(index);
                if (branch instanceof ObjectNode object && branch.path("condition").isNull())
                    object.put("condition", index == 0 ? "是" : "否");
            }
        }
    }

    private void stripNonBusinessFields(JsonNode node) {
        if (node instanceof ObjectNode object) {
            object.remove(Set.of("sourceRefs", "confidence", "reviewStatus", "reviewIssues", "sourceMap", "fingerprint", "status"));
            object.properties().forEach(entry -> stripNonBusinessFields(entry.getValue()));
        } else if (node instanceof ArrayNode array) {
            array.forEach(this::stripNonBusinessFields);
        }
    }

    private <T> T load(String caseId, String name, Class<T> type) throws IOException {
        try (InputStream input = resource(caseId, name)) { return mapper.readValue(input, type); }
    }

    private JsonNode loadTree(String caseId, String name) throws IOException {
        try (InputStream input = resource(caseId, name)) { return mapper.readTree(input); }
    }

    private InputStream resource(String caseId, String name) {
        String path = "/semantic-ai-draft/" + caseId + "/" + name + ".json";
        InputStream input = getClass().getResourceAsStream(path);
        assertThat(input).as(path).isNotNull();
        return input;
    }
}
