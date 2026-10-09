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
        assertThat(provider.minimalTablePrompt().version()).isEqualTo("semantic-ai-minimal-v1");
        assertThat(provider.minimalTablePrompt().system()).contains("只负责业务语义", "transitionAction", "reviewFlags");
        assertThat(provider.minimalTablePrompt().system()).contains("不输出 sourceText", "不负责 Evidence 展开");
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
        assertThat(provider.minimalTablePrompt().renderUserPrompt("{{documentJson}}", documentJson))
                .isEqualTo("以下是本次 Word 的结构化解析 JSON。请只依据它输出 FaultSemanticAiDraft：\n" + documentJson);
    }

    @Test
    void replacesVisionFileName() {
        assertThat(provider.visionPrompt().renderUserPrompt("{{fileName}}", "flow.png"))
                .isEqualTo("请理解随附的故障流程图图片并仅输出 VisionFaultSemanticDraft。图片文件名：flow.png");
    }

    @Test
    void minimalPromptSeparatesTargetFromIndependentTransitionAction() {
        String system = provider.minimalTablePrompt().system();

        assertThat(system).contains("只保留 target 是否已完整表达", "transitionAction=null");
        assertThat(system).contains("后续 Step B", "target.type=step", "B 的 stepNo");
        assertThat(system).contains("终止处理或结果", "target.type=end", "target.text=该处理或结果");
        assertThat(system).contains("先执行独立动作 A，再进入 Step B", "transitionAction=A、target=step B");
        assertThat(system).contains("transitionAction=A、target=end E", "不得是同一件事或同义表达");
        assertThat(system).contains("不得把同一动作同时写入 transitionAction 和 target.text", "不得凭空把 target.text 改写为“处理后流程结束”");
        assertThat(system).doesNotContain("保险丝", "DC/DC 模块", "主电源指示灯", "24V 电源模块");
    }

    private ByteArrayResource validVisionPrompt() {
        return yaml("version: v1\nsystem: vision\nuserTemplate: '{{fileName}}'\n");
    }

    private ByteArrayResource yaml(String content) {
        return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8));
    }
}
