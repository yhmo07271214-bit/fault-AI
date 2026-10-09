package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.faultai.config.AiProperties;
import com.faultai.config.AiTraceProperties;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.service.canonical.CanonicalFaultFlowBuilder;
import com.faultai.service.canonical.CanonicalFaultFlowValidator;
import com.faultai.service.faultdraft.FaultIsolationDraftBuilder;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AiSemanticModeTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final ParsedDocumentResponse document = loadDocument();

    @Test
    void defaultsToLegacyAndBindsExplicitMinimalMode() {
        assertThat(new AiProperties().getSemanticMode()).isEqualTo(AiProperties.SemanticMode.LEGACY);
        AiProperties minimal = Binder.get(new MockEnvironment().withProperty("ai.semantic-mode", "minimal"))
                .bind("ai", Bindable.of(AiProperties.class)).get();
        assertThat(minimal.getSemanticMode()).isEqualTo(AiProperties.SemanticMode.MINIMAL);
        AiProperties legacy = Binder.get(new MockEnvironment().withProperty("ai.semantic-mode", "legacy"))
                .bind("ai", Bindable.of(AiProperties.class)).get();
        assertThat(legacy.getSemanticMode()).isEqualTo(AiProperties.SemanticMode.LEGACY);
    }

    @Test
    void defaultLegacyStillUsesLegacyPromptAndDeserializer() {
        AtomicInteger legacyCalls = new AtomicInteger();
        AtomicInteger minimalCalls = new AtomicInteger();
        AiModelClient client = new AiModelClient() {
            @Override public String recognize(PromptDefinition prompt, ParsedDocumentResponse input) {
                assertThat(prompt.version()).isEqualTo("semantic-draft-v2.5");
                legacyCalls.incrementAndGet();
                return fixture("baseline-semantic");
            }
            @Override public String recognizeMinimal(PromptDefinition prompt, ParsedDocumentResponse input) {
                minimalCalls.incrementAndGet();
                throw new AssertionError("Unexpected minimal call");
            }
        };

        var response = service(new AiProperties(), client).recognize(document);

        assertThat(response.draft().steps()).hasSize(3);
        assertThat(response.draft().steps().get(0).id()).isEqualTo("STEP-T0-R1-C2");
        assertThat(legacyCalls).hasValue(1);
        assertThat(minimalCalls).hasValue(0);
    }

    @Test
    void minimalResponseExpandsBeforeTheSharedStableIdAndValidationPath() {
        AtomicInteger legacyCalls = new AtomicInteger();
        AtomicInteger minimalCalls = new AtomicInteger();
        AiModelClient client = modelClient(fixture("minimal-ai-draft"), legacyCalls, minimalCalls);
        AiProperties properties = new AiProperties();
        properties.setSemanticMode(AiProperties.SemanticMode.MINIMAL);

        var response = service(properties, client).recognize(document);

        assertThat(response.draft().steps()).hasSize(3);
        assertThat(response.draft().steps().get(0).id()).isEqualTo("STEP-T0-R1-C2");
        assertThat(response.draft().steps().get(0).action().evidence().get(0).sourceText())
                .isEqualTo("使用万用表测量 L1-L2、L2-L3、L1-L3 线电压");
        assertThat(response.draft().steps().get(0).branches().get(0).condition()).isEqualTo("是");
        assertThat(response.draft().steps().get(0).branches().get(0).target().stepId()).isEqualTo("STEP-T0-R2-C2");
        assertThat(response.semanticStatus()).isEqualTo("READY");
        assertThat(response.canonicalStatus()).isEqualTo("READY");
        assertThat(legacyCalls).hasValue(0);
        assertThat(minimalCalls).hasValue(1);
    }

    @Test
    void invalidMinimalOutputFailsInExpanderWithoutLegacyFallback() throws Exception {
        for (String fault : new String[] {"cell", "target", "flag"}) {
            ObjectNode minimal = (ObjectNode) mapper.readTree(fixture("minimal-ai-draft"));
            String expectedCode;
            switch (fault) {
                case "cell" -> {
                    ((ArrayNode) minimal.at("/steps/0/action/cellIds")).set(0, TextNode.valueOf("missing-cell"));
                    expectedCode = "EVIDENCE_CELL_NOT_FOUND";
                }
                case "target" -> {
                    ((ObjectNode) minimal.at("/steps/0/branches/0/target")).put("stepNo", 999);
                    expectedCode = "TARGET_STEP_REFERENCE_NOT_FOUND";
                }
                default -> {
                    ((ArrayNode) minimal.at("/steps/0/reviewFlags")).add("UNKNOWN_FLAG");
                    expectedCode = "UNKNOWN_REVIEW_FLAG";
                }
            }
            AtomicInteger legacyCalls = new AtomicInteger();
            AtomicInteger minimalCalls = new AtomicInteger();
            AiProperties properties = new AiProperties();
            properties.setSemanticMode(AiProperties.SemanticMode.MINIMAL);
            AiSemanticRecognitionService service = service(properties,
                    modelClient(mapper.writeValueAsString(minimal), legacyCalls, minimalCalls));

            assertThatThrownBy(() -> service.recognize(document))
                    .as(fault).isInstanceOf(InvalidSemanticDraftException.class)
                    .hasCauseInstanceOf(InvalidSemanticAiDraftException.class)
                    .satisfies(error -> assertThat(((InvalidSemanticDraftException) error).getIssues())
                            .anyMatch(issue -> issue.contains(expectedCode)));
            assertThat(minimalCalls).as(fault + " minimal calls").hasValue(1);
            assertThat(legacyCalls).as(fault + " legacy fallbacks").hasValue(0);
        }
    }

    private AiModelClient modelClient(String response, AtomicInteger legacyCalls, AtomicInteger minimalCalls) {
        return new AiModelClient() {
            @Override public String recognize(PromptDefinition prompt, ParsedDocumentResponse input) {
                legacyCalls.incrementAndGet();
                throw new AssertionError("Unexpected legacy fallback");
            }
            @Override public String recognizeMinimal(PromptDefinition prompt, ParsedDocumentResponse input) {
                assertThat(prompt.version()).isEqualTo("semantic-ai-minimal-v1");
                assertThat(input).isSameAs(document);
                minimalCalls.incrementAndGet();
                return response;
            }
        };
    }

    private AiSemanticRecognitionService service(AiProperties properties, AiModelClient client) {
        SemanticDraftValidator validator = new SemanticDraftValidator();
        return new AiSemanticRecognitionService(client, validator, mapper, properties,
                new StableStepIdNormalizer(), new TopologyFingerprint(),
                new CanonicalFaultFlowBuilder(validator, new CanonicalFaultFlowValidator()),
                new FaultIsolationDraftBuilder(validator), new PromptProvider(), new AiTraceProperties());
    }

    private ParsedDocumentResponse loadDocument() {
        try (InputStream input = getClass().getResourceAsStream("/semantic-ai-draft/01/parsed-document.json")) {
            assertThat(input).isNotNull();
            return mapper.readValue(input, ParsedDocumentResponse.class);
        } catch (IOException exception) { throw new IllegalStateException(exception); }
    }

    private String fixture(String name) {
        try (InputStream input = getClass().getResourceAsStream("/semantic-ai-draft/01/" + name + ".json")) {
            assertThat(input).isNotNull();
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) { throw new IllegalStateException(exception); }
    }
}
