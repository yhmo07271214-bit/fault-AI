package com.faultai.service.ai;

import com.faultai.dto.document.ParsedDocumentResponse;

/** Provider boundary: business recognition does not depend on a particular model SDK. */
public interface AiModelClient {
    String recognize(PromptDefinition prompt, ParsedDocumentResponse document);

    /** Separate output contract; legacy-only implementations remain valid. */
    default String recognizeMinimal(PromptDefinition prompt, ParsedDocumentResponse document) {
        throw new UnsupportedOperationException("Minimal semantic output is not supported by this client.");
    }
}
