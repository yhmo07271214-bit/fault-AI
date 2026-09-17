package com.faultai.dto.semantic;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.dto.document.ParagraphBlock;
import com.faultai.dto.document.TableBlock;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RecognitionRequestJsonTests {
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void readsBatchOneDocumentBlocksFromRecognitionRequestJson() throws Exception {
        String requestJson = """
                {
                  "document": {
                    "documentId": "doc-1", "fileName": "source.docx", "tableCount": 1,
                    "blocks": [
                      {"blockId":"p0","type":"paragraph","order":0,"text":"说明"},
                      {"blockId":"t0","type":"table","order":1,"tableIndex":0,"rowCount":1,"columnCount":1,
                       "rows":[{"rowIndex":0,"cells":[{"cellId":"t0-r0-c0","rowIndex":0,"columnIndex":0,"text":"检查","paragraphs":["检查"],"rowSpan":1,"colSpan":1,"merged":false,"rawMerge":null}]}]}
                    ]
                  }
                }
                """;

        RecognitionRequest request = objectMapper.readValue(requestJson, RecognitionRequest.class);

        assertThat(request.document().blocks().get(0)).isInstanceOf(ParagraphBlock.class);
        assertThat(request.document().blocks().get(1)).isInstanceOf(TableBlock.class);
    }
}
