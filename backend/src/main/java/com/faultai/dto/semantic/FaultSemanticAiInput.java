package com.faultai.dto.semantic;

import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import java.util.List;

/**
 * Stable, business-only view of a parsed Word document sent to the AI provider.
 * Local processing metadata, including {@code documentId}, deliberately stays out.
 */
public record FaultSemanticAiInput(
        String fileName,
        long fileSize,
        int tableCount,
        List<DocumentBlock> blocks
) {
    public static FaultSemanticAiInput from(ParsedDocumentResponse document) {
        return new FaultSemanticAiInput(document.fileName(), document.fileSize(), document.tableCount(), document.blocks());
    }
}
