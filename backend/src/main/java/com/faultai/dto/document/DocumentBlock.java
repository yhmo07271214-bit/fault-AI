package com.faultai.dto.document;

/** One top-level Word body element, kept in the original document order. */
public sealed interface DocumentBlock permits ParagraphBlock, TableBlock {
    String blockId();
    String type();
    int order();
}
