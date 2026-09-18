package com.faultai.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.faultai.service.DocumentParseException;
import com.faultai.service.ai.AiNotConfiguredException;
import com.faultai.service.ai.AiServiceException;
import com.faultai.service.ai.InvalidSemanticDraftException;
import com.faultai.service.ai.ImageInputNotSupportedException;
import com.faultai.service.ai.InvalidVisionSemanticDraftException;
import com.faultai.service.canonical.CanonicalBuildException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalidRequest(IllegalArgumentException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(DocumentParseException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public Map<String, String> invalidDocument(DocumentParseException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(AiNotConfiguredException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> aiNotConfigured(AiNotConfiguredException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(AiServiceException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public Map<String, String> aiFailure(AiServiceException exception) {
        return Map.of("message", exception.getMessage());
    }

    @ExceptionHandler(ImageInputNotSupportedException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public Map<String, String> imageInputUnsupported(ImageInputNotSupportedException exception) {
        return Map.of("message", exception.getMessage(), "code", "CURRENT_MODEL_DOES_NOT_SUPPORT_IMAGE_INPUT");
    }

    @ExceptionHandler(InvalidSemanticDraftException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public Map<String, Object> invalidSemanticDraft(InvalidSemanticDraftException exception) {
        return invalidDraftResponse(exception.getMessage(), exception.getIssues(), exception.getRawModelResponse());
    }

    @ExceptionHandler(InvalidVisionSemanticDraftException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public Map<String, Object> invalidVisionSemanticDraft(InvalidVisionSemanticDraftException exception) {
        return invalidDraftResponse(exception.getMessage(), exception.getIssues(), exception.getRawModelResponse());
    }

    @ExceptionHandler(CanonicalBuildException.class)
    @ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
    public Map<String, Object> invalidCanonicalFlow(CanonicalBuildException exception) {
        return Map.of("message", exception.getMessage(), "issues", exception.getIssues());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> unreadableRequest(HttpMessageNotReadableException exception) {
        return Map.of("message", "请求体格式无效，请使用 Batch1 解析接口返回的结构化文档 JSON。");
    }

    /** Map.of rejects null values; raw model output is legitimately absent on transport failures. */
    private Map<String, Object> invalidDraftResponse(String message, List<String> issues, String rawModelResponse) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("message", message);
        response.put("issues", issues);
        response.put("rawModelResponse", rawModelResponse);
        return response;
    }
}
