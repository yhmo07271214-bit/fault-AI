package com.faultai.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FaultSemanticAiDraftSchemaTests {
    private final JsonNode schema = FaultSemanticAiDraftSchema.json(new ObjectMapper());

    @Test
    void enforcesMinimalShapeAndEnums() {
        assertThat(schema.at("/additionalProperties").asBoolean()).isFalse();
        assertThat(schema.at("/properties/steps/minItems").asInt()).isEqualTo(1);
        assertThat(schema.at("/properties/steps/items/properties/stepNo/minimum").asInt()).isEqualTo(1);
        assertThat(schema.at("/$defs/decision/properties/type/enum").toString()).contains("yesNo", "choice").doesNotContain("none");
        assertThat(schema.at("/$defs/target/properties/type/enum").toString()).contains("step", "end", "unresolved");
        assertThat(schema.at("/$defs/branch/properties/answerRole/enum").toString()).isEqualTo("[\"yes\",\"no\",null]");
        assertThat(schema.at("/properties/steps/items/properties/reviewFlags/items/enum").toString())
                .contains("STEP_BUSINESS_CONFLICT", "DUPLICATE_BUSINESS_STEP").doesNotContain("TRANSITION_ACTION_AMBIGUOUS");
        assertThat(schema.at("/$defs/branch/properties/reviewFlags/items/enum").toString())
                .contains("TRANSITION_ACTION_AMBIGUOUS").doesNotContain("STEP_BUSINESS_CONFLICT");
        assertThat(schema.at("/$defs/semanticText/properties/cellIds/minItems").asInt()).isEqualTo(1);
        assertThat(schema.at("/$defs/decision/properties/cellIds/minItems").asInt()).isEqualTo(1);
        assertThat(schema.at("/$defs/branch/properties/cellIds/minItems").asInt()).isEqualTo(1);
        assertThat(schema.at("/$defs/semanticText/properties/cellIds/items/type").asText()).isEqualTo("string");
    }

    @Test
    void excludesFullDraftAndProviderIssueFields() {
        String json = schema.toString();
        assertThat(json).doesNotContain("sourceText", "confidence", "context", "severity", "message", "sourceStepLabel", "evidence");
    }
}
