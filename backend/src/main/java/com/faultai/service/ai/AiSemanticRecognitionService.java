package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiProperties;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.RecognitionResponse;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AiSemanticRecognitionService {
    private final AiModelClient aiModelClient;
    private final SemanticDraftValidator validator;
    private final ObjectMapper objectMapper;
    private final AiProperties properties;
    private final StableStepIdNormalizer stableStepIdNormalizer;
    private final TopologyFingerprint topologyFingerprint;

    public AiSemanticRecognitionService(
            AiModelClient aiModelClient,
            SemanticDraftValidator validator,
            ObjectMapper objectMapper,
            AiProperties properties,
            StableStepIdNormalizer stableStepIdNormalizer,
            TopologyFingerprint topologyFingerprint
    ) {
        this.aiModelClient = aiModelClient;
        this.validator = validator;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.stableStepIdNormalizer = stableStepIdNormalizer;
        this.topologyFingerprint = topologyFingerprint;
    }

    public RecognitionResponse recognize(ParsedDocumentResponse document) {
        String rawResponse = aiModelClient.recognize(FaultSemanticPrompt.SYSTEM, document);
        try {
            FaultSemanticDraft draft = stableStepIdNormalizer.normalize(
                    objectMapper.readValue(rawResponse, FaultSemanticDraft.class), rawResponse);
            SemanticDraftValidator.ValidationResult validation = validator.validate(draft, document);
            if (validation.hasErrors()) {
                throw new InvalidSemanticDraftException("AI 返回结果未通过结构校验。", rawResponse, validation.errors(), null);
            }
            draft = withTopologyIssues(draft, validation.topologyIssues());
            String requestedMode = properties.getInputMode() == null ? "structured" : properties.getInputMode().trim().toLowerCase();
            String note = "hybrid".equals(requestedMode)
                    ? "当前客户端未启用原始 Word 文件传输，已回退为 structured。"
                    : "结构化解析 JSON 作为主输入。";
            return new RecognitionResponse(draft, "structured", note, rawResponse, topologyFingerprint.create(draft));
        } catch (InvalidSemanticDraftException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new InvalidSemanticDraftException("AI 返回的内容不是可用的 Fault Semantic Draft JSON。", rawResponse,
                    List.of("无法将模型输出解析为预期 JSON。"), exception);
        }
    }

    private FaultSemanticDraft withTopologyIssues(FaultSemanticDraft draft, List<String> topologyIssues) {
        if (topologyIssues.isEmpty()) return draft;
        List<String> issues = new java.util.ArrayList<>();
        if (draft.issues() != null) issues.addAll(draft.issues());
        issues.addAll(topologyIssues);
        return new FaultSemanticDraft(draft.documentSummary(), draft.steps(), List.copyOf(issues));
    }
}
