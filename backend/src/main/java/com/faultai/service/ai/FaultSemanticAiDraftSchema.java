package com.faultai.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Offline schema for the minimal AI output; the production model client does not use it. */
public final class FaultSemanticAiDraftSchema {
    private FaultSemanticAiDraftSchema() {}

    public static JsonNode json(ObjectMapper mapper) {
        try {
            return mapper.readTree("""
                    {
                      "type":"object", "additionalProperties":false,
                      "required":["documentSummary","steps"],
                      "properties":{
                        "documentSummary":{"type":"object","additionalProperties":false,
                          "required":["faultCode","faultDescription"],
                          "properties":{"faultCode":{"type":["string","null"]},"faultDescription":{"type":["string","null"]}}},
                        "steps":{"type":"array","minItems":1,"items":{"type":"object","additionalProperties":false,
                          "required":["stepNo","subject","action","decision","branches","reviewFlags"],
                          "properties":{
                            "stepNo":{"type":"integer","minimum":1},
                            "subject":{"anyOf":[{"$ref":"#/$defs/semanticText"},{"type":"null"}]},
                            "action":{"$ref":"#/$defs/semanticText"},
                            "decision":{"anyOf":[{"$ref":"#/$defs/decision"},{"type":"null"}]},
                            "branches":{"type":"array","items":{"$ref":"#/$defs/branch"}},
                            "reviewFlags":{"type":"array","items":{"type":"string","enum":["STEP_BUSINESS_CONFLICT","DUPLICATE_BUSINESS_STEP"]}}
                          }}}
                      },
                      "$defs":{
                        "semanticText":{"type":"object","additionalProperties":false,"required":["text","cellIds"],
                          "properties":{"text":{"type":"string","minLength":1},"cellIds":{"type":"array","minItems":1,"items":{"type":"string"}}}},
                        "decision":{"type":"object","additionalProperties":false,"required":["type","question","criterion","cellIds"],
                          "properties":{"type":{"type":"string","enum":["yesNo","choice"]},"question":{"type":["string","null"]},
                            "criterion":{"type":["string","null"]},"cellIds":{"type":"array","minItems":1,"items":{"type":"string"}}}},
                        "target":{"type":"object","additionalProperties":false,"required":["type","stepNo","text","candidateStepNos"],
                          "properties":{"type":{"type":"string","enum":["step","end","unresolved"]},"stepNo":{"type":["integer","null"]},
                            "text":{"type":["string","null"]},"candidateStepNos":{"type":"array","items":{"type":"integer"}}}},
                        "branch":{"type":"object","additionalProperties":false,
                          "required":["condition","answerRole","transitionAction","target","cellIds","reviewFlags"],
                          "properties":{"condition":{"type":["string","null"]},"answerRole":{"type":["string","null"],"enum":["yes","no",null]},
                            "transitionAction":{"anyOf":[{"$ref":"#/$defs/semanticText"},{"type":"null"}]},"target":{"$ref":"#/$defs/target"},
                            "cellIds":{"type":"array","minItems":1,"items":{"type":"string"}},
                            "reviewFlags":{"type":"array","items":{"type":"string","enum":["TRANSITION_ACTION_AMBIGUOUS"]}}}}
                      }
                    }
                    """);
        } catch (Exception exception) {
            throw new IllegalStateException("Minimal Fault Semantic AI Draft schema is invalid.", exception);
        }
    }
}
