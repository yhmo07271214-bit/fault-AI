package com.faultai.dto.document;

import java.util.List;

public record ParsedDocumentResponse(String documentId, String fileName, long fileSize, int tableCount, List<DocumentBlock> blocks) {}
