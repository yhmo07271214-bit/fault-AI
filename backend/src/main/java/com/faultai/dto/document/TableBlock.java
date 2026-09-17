package com.faultai.dto.document;

import java.util.List;

public record TableBlock(
        String blockId,
        String type,
        int order,
        int tableIndex,
        int rowCount,
        int columnCount,
        List<TableRow> rows
) implements DocumentBlock {
    public TableBlock(String blockId, int order, int tableIndex, int rowCount, int columnCount, List<TableRow> rows) {
        this(blockId, "table", order, tableIndex, rowCount, columnCount, rows);
    }
}
