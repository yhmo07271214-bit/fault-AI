package com.faultai.controller;

import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.Test;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class HealthControllerTests {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthIsUp() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void acceptsDocxUpload() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "example.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "placeholder".getBytes());
        mockMvc.perform(multipart("/api/files/upload").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.originalFilename").value("example.docx"))
                .andExpect(jsonPath("$.size").value(11));
    }

    @Test
    void rejectsNonDocxUpload() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "example.txt", MediaType.TEXT_PLAIN_VALUE, "text".getBytes());
        mockMvc.perform(multipart("/api/files/upload").file(file))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void parsesDocxIntoOrderedBlocks() throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("表格前的上下文");
            document.createTable(1, 1).getRow(0).getCell(0).setText("保持原文");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.write(output);
            MockMultipartFile file = new MockMultipartFile("file", "input.docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document", output.toByteArray());

            mockMvc.perform(multipart("/api/documents/parse").file(file))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.fileName").value("input.docx"))
                    .andExpect(jsonPath("$.tableCount").value(1))
                    .andExpect(jsonPath("$.blocks[0].type").value("paragraph"))
                    .andExpect(jsonPath("$.blocks[1].type").value("table"))
                    .andExpect(jsonPath("$.blocks[1].rows[0].cells[0].cellId").value("t0-r0-c0"));
        }
    }
}
