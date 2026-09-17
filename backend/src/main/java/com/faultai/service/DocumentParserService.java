package com.faultai.service;

import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParagraphBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.RawMergeInfo;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.document.TableRow;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.poi.xwpf.usermodel.BodyElementType;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.springframework.stereotype.Service;

/**
 * Faithfully extracts document structure only. It intentionally makes no assumptions about
 * headers, fault terminology, or relationships between cells.
 */
@Service
public class DocumentParserService {
    public ParsedDocumentResponse parse(String fileName, byte[] content) {
        if (content == null || content.length == 0) {
            throw new IllegalArgumentException("请选择非空的 .docx 文件。");
        }

        try (XWPFDocument document = new XWPFDocument(new java.io.ByteArrayInputStream(content))) {
            List<DocumentBlock> blocks = new ArrayList<>();
            int order = 0;
            int paragraphIndex = 0;
            int tableIndex = 0;

            for (IBodyElement element : document.getBodyElements()) {
                if (element.getElementType() == BodyElementType.PARAGRAPH) {
                    XWPFParagraph paragraph = (XWPFParagraph) element;
                    blocks.add(new ParagraphBlock("p-%03d".formatted(paragraphIndex++), order++, paragraph.getText()));
                } else if (element.getElementType() == BodyElementType.TABLE) {
                    blocks.add(parseTable((XWPFTable) element, "t-%03d".formatted(tableIndex), order++, tableIndex));
                    tableIndex++;
                }
            }
            return new ParsedDocumentResponse(UUID.randomUUID().toString(), fileName, content.length, tableIndex, List.copyOf(blocks));
        } catch (IOException | RuntimeException exception) {
            throw new DocumentParseException("无法解析该 Word 文件，请确认文件未损坏且为有效的 .docx 格式。", exception);
        }
    }

    private TableBlock parseTable(XWPFTable table, String blockId, int order, int tableIndex) {
        List<MutableRow> mutableRows = new ArrayList<>();
        Map<Integer, MutableCell> verticalOrigins = new HashMap<>();
        var tableGrid = table.getCTTbl().getTblGrid();
        int columnCount = tableGrid == null ? 0 : tableGrid.sizeOfGridColArray();

        for (int rowIndex = 0; rowIndex < table.getNumberOfRows(); rowIndex++) {
            XWPFTableRow row = table.getRow(rowIndex);
            List<MutableCell> currentRow = new ArrayList<>();
            int columnIndex = 0;

            for (XWPFTableCell sourceCell : row.getTableCells()) {
                CTTcPr properties = sourceCell.getCTTc().getTcPr();
                int gridSpan = properties != null && properties.isSetGridSpan() ? properties.getGridSpan().getVal().intValue() : 1;
                gridSpan = Math.max(1, gridSpan);
                String verticalMerge = mergeValue(properties == null || !properties.isSetVMerge() ? null : properties.getVMerge().getVal());
                String horizontalMerge = mergeValue(properties == null || !properties.isSetHMerge() ? null : properties.getHMerge().getVal());
                boolean verticalContinuation = properties != null && properties.isSetVMerge()
                        && (properties.getVMerge().getVal() == null || properties.getVMerge().getVal() == STMerge.CONTINUE);
                boolean horizontalContinuation = properties != null && properties.isSetHMerge()
                        && (properties.getHMerge().getVal() == null || properties.getHMerge().getVal() == STMerge.CONTINUE);

                if (verticalContinuation) {
                    Set<MutableCell> extended = new HashSet<>();
                    for (int gridColumn = columnIndex; gridColumn < columnIndex + gridSpan; gridColumn++) {
                        MutableCell origin = verticalOrigins.get(gridColumn);
                        if (origin != null && extended.add(origin)) {
                            origin.rowSpan++;
                        }
                    }
                } else if (horizontalContinuation && !currentRow.isEmpty()) {
                    MutableCell origin = currentRow.get(currentRow.size() - 1);
                    origin.colSpan += gridSpan;
                    origin.merged = true;
                    for (int gridColumn = columnIndex; gridColumn < columnIndex + gridSpan; gridColumn++) {
                        verticalOrigins.remove(gridColumn);
                    }
                } else {
                    List<String> paragraphs = sourceCell.getParagraphs().stream().map(XWPFParagraph::getText).toList();
                    MutableCell parsedCell = new MutableCell(
                            "t%d-r%d-c%d".formatted(tableIndex, rowIndex, columnIndex),
                            rowIndex,
                            columnIndex,
                            String.join("\n", paragraphs),
                            paragraphs,
                            gridSpan,
                            gridSpan > 1 || verticalMerge != null || horizontalMerge != null,
                            new RawMergeInfo(gridSpan == 1 ? null : gridSpan, verticalMerge, horizontalMerge)
                    );
                    currentRow.add(parsedCell);
                    for (int gridColumn = columnIndex; gridColumn < columnIndex + gridSpan; gridColumn++) {
                        if (properties != null && properties.isSetVMerge()) {
                            verticalOrigins.put(gridColumn, parsedCell);
                        } else {
                            verticalOrigins.remove(gridColumn);
                        }
                    }
                }
                columnIndex += gridSpan;
            }
            columnCount = Math.max(columnCount, columnIndex);
            mutableRows.add(new MutableRow(rowIndex, currentRow));
        }

        List<TableRow> rows = mutableRows.stream()
                .map(row -> new TableRow(row.rowIndex, row.cells.stream().map(MutableCell::toResponse).toList()))
                .toList();
        return new TableBlock(blockId, order, tableIndex, table.getNumberOfRows(), columnCount, rows);
    }

    private String mergeValue(STMerge.Enum value) {
        return value == null ? null : value.toString().toLowerCase(Locale.ROOT);
    }

    private static final class MutableCell {
        private final String cellId;
        private final int rowIndex;
        private final int columnIndex;
        private final String text;
        private final List<String> paragraphs;
        private int rowSpan = 1;
        private int colSpan;
        private boolean merged;
        private final RawMergeInfo rawMerge;

        private MutableCell(String cellId, int rowIndex, int columnIndex, String text, List<String> paragraphs,
                            int colSpan, boolean merged, RawMergeInfo rawMerge) {
            this.cellId = cellId;
            this.rowIndex = rowIndex;
            this.columnIndex = columnIndex;
            this.text = text;
            this.paragraphs = paragraphs;
            this.colSpan = colSpan;
            this.merged = merged;
            this.rawMerge = rawMerge;
        }

        private TableCell toResponse() {
            return new TableCell(cellId, rowIndex, columnIndex, text, paragraphs, rowSpan, colSpan, merged, rawMerge);
        }
    }

    private record MutableRow(int rowIndex, List<MutableCell> cells) {}
}
