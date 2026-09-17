package com.faultai.dto.document;

import java.util.List;

public record TableCell(
        String cellId,
        int rowIndex,
        int columnIndex,
        String text,
        List<String> paragraphs,
        int rowSpan,
        int colSpan,
        boolean merged,
        RawMergeInfo rawMerge
) {}
