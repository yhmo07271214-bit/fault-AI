package com.faultai.service.ai;

import com.faultai.dto.document.ParsedDocumentResponse;

/** Provider boundary: business recognition does not depend on a particular model SDK. */
public interface AiModelClient {
    String recognize(String systemPrompt, ParsedDocumentResponse document);
}
