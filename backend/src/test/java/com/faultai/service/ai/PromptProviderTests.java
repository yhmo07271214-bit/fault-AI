package com.faultai.service.ai;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromptProviderTests {
    private final PromptProvider provider = new PromptProvider();

    @Test
    void loadsIndependentWordAndVisionPromptResources() {
        assertThat(provider.tablePrompt().version()).isEqualTo("semantic-draft-v2.5");
        assertThat(provider.tablePrompt().system()).contains("故障隔离/故障排查的 Word 文档");
        assertThat(provider.visionPrompt().version()).isEqualTo("vision-semantic-v1.1");
        assertThat(provider.visionPrompt().system()).contains("故障流程图理解专家");
    }

    @Test
    void rejectsMissingRequiredPromptFields() {
        ByteArrayResource invalid = yaml("version: ''\nsystem: ''\nuserTemplate: ''\n");

        assertThatThrownBy(() -> new PromptProvider(invalid, validVisionPrompt()))
                .isInstanceOf(PromptConfigurationException.class)
                .hasMessageContaining("version、system、userTemplate");
    }

    @Test
    void replacesWordDocumentJsonWithoutChangingItsContent() {
        String documentJson = "{\"fileName\":\"样例.docx\",\"blocks\":[]}";

        assertThat(provider.tablePrompt().renderUserPrompt("{{documentJson}}", documentJson))
                .isEqualTo("以下是本次 Word 的结构化解析 JSON。请只依据它输出 Fault Semantic Draft：\n" + documentJson);
    }

    @Test
    void replacesVisionFileName() {
        assertThat(provider.visionPrompt().renderUserPrompt("{{fileName}}", "flow.png"))
                .isEqualTo("请理解随附的故障流程图图片并仅输出 VisionFaultSemanticDraft。图片文件名：flow.png");
    }

    private ByteArrayResource validVisionPrompt() {
        return yaml("version: v1\nsystem: vision\nuserTemplate: '{{fileName}}'\n");
    }

    private ByteArrayResource yaml(String content) {
        return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8));
    }
}
