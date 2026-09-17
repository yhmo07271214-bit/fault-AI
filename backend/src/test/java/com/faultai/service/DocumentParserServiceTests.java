package com.faultai.service;

import com.faultai.dto.document.ParagraphBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.TableBlock;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;

import static org.assertj.core.api.Assertions.assertThat;

class DocumentParserServiceTests {
    private final DocumentParserService parser = new DocumentParserService();

    @Test
    void preservesParagraphTableParagraphOrderAndCellLocations() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("故障代码：F01-01");
            XWPFTable table = document.createTable(2, 3);
            table.getRow(0).getCell(0).setText("任意列 A");
            table.getRow(0).getCell(1).setText("任意列 B");
            table.getRow(0).getCell(2).setText("任意列 C");
            table.getRow(1).getCell(0).setText("内容一");
            table.getRow(1).getCell(1).setText("");
            table.getRow(1).getCell(2).setText("第一行\n第二行");
            document.createParagraph().createRun().setText("表格后的补充说明");

            ParsedDocumentResponse parsed = parser.parse("context.docx", write(document));

            assertThat(parsed.tableCount()).isEqualTo(1);
            assertThat(parsed.blocks()).hasSize(3);
            assertThat(parsed.blocks().get(0)).isInstanceOf(ParagraphBlock.class);
            assertThat(((ParagraphBlock) parsed.blocks().get(0)).text()).isEqualTo("故障代码：F01-01");
            assertThat(parsed.blocks().get(1)).isInstanceOf(TableBlock.class);
            assertThat(((TableBlock) parsed.blocks().get(1)).rows().get(1).cells())
                    .extracting(cell -> cell.cellId()).containsExactly("t0-r1-c0", "t0-r1-c1", "t0-r1-c2");
            assertThat(((TableBlock) parsed.blocks().get(1)).rows().get(1).cells().get(1).text()).isEmpty();
            assertThat(((ParagraphBlock) parsed.blocks().get(2)).text()).isEqualTo("表格后的补充说明");
        }
    }

    @Test
    void translatesGridSpanAndVerticalMergeWithoutDroppingTheGrid() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFTable table = document.createTable(3, 3);
            table.getRow(0).getCell(0).setText("跨两列的标题");
            table.getRow(0).getCell(2).setText("第三列标题");
            table.getRow(0).getCell(0).getCTTc().addNewTcPr().addNewGridSpan().setVal(BigInteger.valueOf(2));
            table.getRow(0).removeCell(1);

            table.getRow(1).getCell(0).setText("纵向合并");
            table.getRow(1).getCell(0).getCTTc().addNewTcPr().addNewVMerge().setVal(STMerge.RESTART);
            table.getRow(2).getCell(0).getCTTc().addNewTcPr().addNewVMerge().setVal(STMerge.CONTINUE);

            ParsedDocumentResponse parsed = parser.parse("merged.docx", write(document));
            TableBlock result = (TableBlock) parsed.blocks().get(0);

            assertThat(result.columnCount()).isEqualTo(3);
            assertThat(result.rows().get(0).cells().get(0).colSpan()).isEqualTo(2);
            assertThat(result.rows().get(0).cells().get(0).merged()).isTrue();
            assertThat(result.rows().get(1).cells().get(0).rowSpan()).isEqualTo(2);
            assertThat(result.rows().get(2).cells()).noneMatch(cell -> cell.columnIndex() == 0);
        }
    }

    @Test
    void keepsParagraphsWhenDocumentHasNoTables() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("没有表格的说明文字");
            ParsedDocumentResponse parsed = parser.parse("plain.docx", write(document));

            assertThat(parsed.tableCount()).isZero();
            assertThat(parsed.blocks()).hasSize(1);
            assertThat(((ParagraphBlock) parsed.blocks().get(0)).text()).isEqualTo("没有表格的说明文字");
        }
    }

    private byte[] write(XWPFDocument document) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        document.write(output);
        return output.toByteArray();
    }
}
