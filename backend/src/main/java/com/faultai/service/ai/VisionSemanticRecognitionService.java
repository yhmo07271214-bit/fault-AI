package com.faultai.service.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.faultai.config.AiTraceProperties;
import com.faultai.dto.vision.*;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.service.faultdraft.FaultIsolationDraftBuildException;
import com.faultai.service.faultdraft.VisionFaultIsolationDraftBuilder;
import com.faultai.service.debug.*;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class VisionSemanticRecognitionService {
    private final HttpAiModelClient client; private final ObjectMapper mapper; private final VisionSemanticDraftValidator validator; private final VisionFaultIsolationDraftBuilder faultDraftBuilder; private final PromptProvider promptProvider; private final AiTraceProperties traceProperties;
    public VisionSemanticRecognitionService(HttpAiModelClient client, ObjectMapper mapper, VisionSemanticDraftValidator validator, VisionFaultIsolationDraftBuilder faultDraftBuilder, PromptProvider promptProvider, AiTraceProperties traceProperties) { this.client = client; this.mapper = mapper; this.validator = validator; this.faultDraftBuilder = faultDraftBuilder; this.promptProvider = promptProvider; this.traceProperties = traceProperties; }
    public VisionRecognitionResponse recognize(MultipartFile file) {
        validateUpload(file);
        DebugTrace trace = DebugTrace.start(file.getOriginalFilename()); RecognitionTimingCollector timing = new RecognitionTimingCollector(trace.requestId(), trace);
        AiTraceRecord aiTrace = new AiTraceRecord(traceProperties.isEnabled(), traceProperties.isRawEnabled(), trace.requestId(), "IMAGE", file.getOriginalFilename());
        DebugTraceContext.set(trace); DebugTraceContext.setTiming(timing); AiTraceContext.set(aiTrace); String raw = null;
        try {
            long inputStart = System.nanoTime();
            trace.stage(1, "IMAGE_INPUT"); trace.line("fileName=" + file.getOriginalFilename() + "\ncontentType=" + mediaType(file) + "\nfileSize=" + file.getSize());
            byte[] bytes = file.getBytes(); timing.inputPreparation((System.nanoTime() - inputStart) / 1_000_000);
            raw = client.recognizeImage(promptProvider.visionPrompt(), bytes, mediaType(file), file.getOriginalFilename());
            long parseStart = System.nanoTime(); VisionFaultSemanticDraft draft;
            try { draft = mapper.readValue(raw, VisionFaultSemanticDraft.class); long parseMs = (System.nanoTime() - parseStart) / 1_000_000; timing.aiResponseParse(parseMs); aiTrace.responseJsonParse(true, parseMs); }
            catch (Exception exception) { aiTrace.responseJsonParse(false, (System.nanoTime() - parseStart) / 1_000_000); aiTrace.fail("JSON_PARSE", exception); throw exception; }
            long validationStart = System.nanoTime(); List<String> errors = validator.validate(draft); long validationMs = (System.nanoTime() - validationStart) / 1_000_000; aiTrace.validation(errors.isEmpty(), validationMs);
            if (!errors.isEmpty()) { InvalidVisionSemanticDraftException exception = new InvalidVisionSemanticDraftException("AI 返回结果未通过 Vision Semantic 结构校验。", raw, errors, null); aiTrace.fail("BUSINESS_VALIDATION", exception); throw exception; }
            trace.stage(5, "VISION_SEMANTIC"); trace.json("Vision Semantic", draft, mapper);
            long draftBuildStart = System.nanoTime(); FaultIsolationDraft faultDraft = faultDraftBuilder.build(draft); long draftBuildMs = (System.nanoTime() - draftBuildStart) / 1_000_000; timing.faultDraftBuild(draftBuildMs); aiTrace.semanticDraftBuild(true, draftBuildMs);
            trace.stage(6, "VISION_FAULT_DRAFT_BUILD"); trace.json("Vision Fault Isolation Draft", faultDraft, mapper);
            recordFinalResult(aiTrace, draft);
            return new VisionRecognitionResponse(trace.requestId(), "IMAGE", draft, faultDraft, "json_schema", raw, trace.fileName(), timing.snapshot());
        } catch (InvalidVisionSemanticDraftException | AiServiceException e) { aiTrace.fail("SEMANTIC_BUILD", e); throw e; }
        catch (FaultIsolationDraftBuildException e) { aiTrace.semanticDraftBuild(false, 0); aiTrace.fail("SEMANTIC_BUILD", e); throw new InvalidVisionSemanticDraftException("Vision Semantic 无法生成 Fault Isolation Draft。", raw, e.getIssues(), e); }
        catch (Exception e) { aiTrace.fail("UNKNOWN", e); throw new InvalidVisionSemanticDraftException("AI 返回的内容不是可用的 VisionFaultSemanticDraft JSON。", raw, List.of("无法将模型输出解析为预期 JSON。"), e); }
        finally { aiTrace.emit(trace, mapper); AiTraceContext.clear(); DebugTraceContext.clear(); trace.close(); }
    }
    private void recordFinalResult(AiTraceRecord aiTrace, VisionFaultSemanticDraft draft) {
        int actionCount = safe(draft.steps()).stream().mapToInt(step -> safe(step.actions()).size()).sum() + safe(draft.procedureEnds()).stream().mapToInt(end -> safe(end.actions()).size()).sum();
        int questionCount = (int) safe(draft.steps()).stream().filter(step -> step.decision() != null && org.springframework.util.StringUtils.hasText(step.decision().question())).count();
        int branchCount = safe(draft.steps()).stream().mapToInt(step -> safe(step.branches()).size()).sum();
        java.util.Map<String, Integer> reviewTypes = new java.util.LinkedHashMap<>(); safe(draft.reviewIssues()).forEach(issue -> reviewTypes.merge(issue.code(), 1, Integer::sum));
        aiTrace.finalResult(draft.status(), actionCount, questionCount, safe(draft.procedureEnds()).size(), branchCount, reviewTypes);
    }
    private <T> List<T> safe(List<T> value) { return value == null ? List.of() : value; }
    private void validateUpload(MultipartFile file) { if (file == null || file.isEmpty()) throw new IllegalArgumentException("请上传一张流程图图片。"); if (file.getSize() > 10 * 1024 * 1024) throw new IllegalArgumentException("图片大小不能超过 10MB。"); String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(); if (!(name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp"))) throw new IllegalArgumentException("仅支持 PNG、JPG、JPEG、WEBP 格式的流程图图片。"); }
    private String mediaType(MultipartFile file) { String type = file.getContentType(); if (type != null && type.startsWith("image/")) return type; String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(); return name.endsWith(".png") ? "image/png" : name.endsWith(".webp") ? "image/webp" : "image/jpeg"; }
}
