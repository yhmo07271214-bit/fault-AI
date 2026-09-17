package com.faultai.dto.document;

public record ParagraphBlock(String blockId, String type, int order, String text) implements DocumentBlock {
    public ParagraphBlock(String blockId, int order, String text) {
        this(blockId, "paragraph", order, text);
    }
}
