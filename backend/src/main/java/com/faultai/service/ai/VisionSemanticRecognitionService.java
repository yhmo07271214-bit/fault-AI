package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.dto.vision.*;
import com.faultai.service.debug.*;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class VisionSemanticRecognitionService {
    private final HttpAiModelClient client; private final ObjectMapper mapper; private final VisionSemanticDraftValidator validator;
    public VisionSemanticRecognitionService(HttpAiModelClient client, ObjectMapper mapper, VisionSemanticDraftValidator validator) { this.client = client; this.mapper = mapper; this.validator = validator; }
    public VisionRecognitionResponse recognize(MultipartFile file) {
        validateUpload(file);
        DebugTrace trace = DebugTrace.start(file.getOriginalFilename()); RecognitionTimingCollector timing = new RecognitionTimingCollector(trace.requestId(), trace);
        DebugTraceContext.set(trace); DebugTraceContext.setTiming(timing); String raw = null;
        try {
            long inputStart = System.nanoTime();
            trace.stage(1, "IMAGE_INPUT"); trace.line("fileName=" + file.getOriginalFilename() + "\ncontentType=" + mediaType(file) + "\nfileSize=" + file.getSize());
            byte[] bytes = file.getBytes(); timing.inputPreparation((System.nanoTime() - inputStart) / 1_000_000);
            raw = client.recognizeImage(VisionFaultSemanticPrompt.SYSTEM, bytes, mediaType(file), file.getOriginalFilename());
            long parseStart = System.nanoTime(); VisionFaultSemanticDraft draft = mapper.readValue(raw, VisionFaultSemanticDraft.class); timing.aiResponseParse((System.nanoTime() - parseStart) / 1_000_000);
            List<String> errors = validator.validate(draft);
            if (!errors.isEmpty()) throw new InvalidVisionSemanticDraftException("AI 返回结果未通过 Vision Semantic 结构校验。", raw, errors, null);
            trace.stage(5, "VISION_SEMANTIC"); trace.json("Vision Semantic", draft, mapper);
            return new VisionRecognitionResponse(trace.requestId(), "IMAGE", draft, "json_schema", raw, trace.fileName(), timing.snapshot());
        } catch (InvalidVisionSemanticDraftException | AiServiceException e) { throw e; }
        catch (Exception e) { throw new InvalidVisionSemanticDraftException("AI 返回的内容不是可用的 VisionFaultSemanticDraft JSON。", raw, List.of("无法将模型输出解析为预期 JSON。"), e); }
        finally { DebugTraceContext.clear(); trace.close(); }
    }
    private void validateUpload(MultipartFile file) { if (file == null || file.isEmpty()) throw new IllegalArgumentException("请上传一张流程图图片。"); if (file.getSize() > 10 * 1024 * 1024) throw new IllegalArgumentException("图片大小不能超过 10MB。"); String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(); if (!(name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp"))) throw new IllegalArgumentException("仅支持 PNG、JPG、JPEG、WEBP 格式的流程图图片。"); }
    private String mediaType(MultipartFile file) { String type = file.getContentType(); if (type != null && type.startsWith("image/")) return type; String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(); return name.endsWith(".png") ? "image/png" : name.endsWith(".webp") ? "image/webp" : "image/jpeg"; }
}
