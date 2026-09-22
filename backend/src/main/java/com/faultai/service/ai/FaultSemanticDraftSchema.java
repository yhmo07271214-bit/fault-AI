package com.faultai.service.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Strict JSON Schema supplied to models that support structured output. */
public final class FaultSemanticDraftSchema {
    private FaultSemanticDraftSchema() {}

    public static JsonNode json(ObjectMapper mapper) {
        try {
            return mapper.readTree("""
                {
                  "type": "object",
                  "additionalProperties": false,
                  "required": ["documentSummary", "steps", "issues"],
                  "properties": {
                    "documentSummary": {"type": "object", "additionalProperties": false, "required": ["faultCode", "faultDescription"], "properties": {"faultCode": {"type": ["string", "null"]}, "faultDescription": {"type": ["string", "null"]}}},
                    "steps": {
                      "type": "array",
                      "minItems": 1,
                      "items": {
                        "type": "object",
                        "additionalProperties": false,
                        "required": ["aiLocalId", "sourceStepLabel", "subject", "action", "decision", "branches", "context", "confidence", "issues"],
                        "properties": {
                          "aiLocalId": {"type": "string"},
                          "sourceStepLabel": {"type": ["string", "null"]},
                          "subject": {"type": ["object", "null"], "additionalProperties": false, "required": ["text", "evidence"], "properties": {"text": {"type": "string"}, "evidence": {"type": "array", "items": {"$ref": "#/$defs/evidence"}}}},
                          "action": {"type": "object", "additionalProperties": false, "required": ["text", "evidence"], "properties": {"text": {"type": "string"}, "evidence": {"type": "array", "items": {"$ref": "#/$defs/evidence"}}}},
                          "decision": {"type": "object", "additionalProperties": false, "required": ["type", "question", "criterion", "evidence"], "properties": {"type": {"type": "string", "enum": ["yesNo", "choice", "none"]}, "question": {"type": ["string", "null"]}, "criterion": {"type": ["string", "null"]}, "evidence": {"type": "array", "items": {"$ref": "#/$defs/evidence"}}}},
                          "branches": {"type": "array", "items": {"type": "object", "additionalProperties": false, "required": ["condition", "answerRole", "transitionAction", "target", "evidence", "confidence", "issues"], "properties": {
                            "condition": {"type": ["string", "null"]},
                            "answerRole": {"type": ["string", "null"], "enum": ["yes", "no", null]},
                            "transitionAction": {"type": ["object", "null"], "additionalProperties": false, "required": ["text", "evidence"], "properties": {"text": {"type": "string"}, "evidence": {"type": "array", "items": {"$ref": "#/$defs/evidence"}}}},
                            "target": {"type": "object", "additionalProperties": false, "required": ["type", "stepId", "text", "candidateStepIds"], "properties": {"type": {"type": "string", "enum": ["step", "end", "unresolved"]}, "stepId": {"type": ["string", "null"]}, "text": {"type": ["string", "null"]}, "candidateStepIds": {"type": "array", "items": {"type": "string"}}}},
                            "evidence": {"type": "array", "items": {"$ref": "#/$defs/evidence"}},
                            "confidence": {"type": ["number", "null"]},
                            "issues": {"type": "array", "items": {"$ref": "#/$defs/semanticIssue"}}
                          }}},
                          "context": {"type": "array", "items": {"type": "object", "additionalProperties": false, "required": ["role", "text", "evidence"], "properties": {"role": {"type": "string"}, "text": {"type": "string"}, "evidence": {"type": "array", "items": {"$ref": "#/$defs/evidence"}}}}},
                          "confidence": {"type": ["number", "null"]},
                          "issues": {"type": "array", "items": {"$ref": "#/$defs/semanticIssue"}}
                        }
                      }
                    },
                    "issues": {"type": "array", "items": {"$ref": "#/$defs/semanticIssue"}}
                  },
                  "$defs": {
                    "evidence": {"type": "object", "additionalProperties": false, "required": ["cellId", "sourceText"], "properties": {"cellId": {"type": "string"}, "sourceText": {"type": "string"}}},
                    "semanticIssue": {"type": "object", "additionalProperties": false, "required": ["code", "severity", "message"], "properties": {"code": {"type": "string"}, "severity": {"type": "string", "enum": ["info", "warning", "blocking"]}, "message": {"type": "string"}}}
                  }
                }
                """);
        } catch (Exception exception) {
            throw new IllegalStateException("Fault Semantic Draft schema is invalid.", exception);
        }
    }
}
