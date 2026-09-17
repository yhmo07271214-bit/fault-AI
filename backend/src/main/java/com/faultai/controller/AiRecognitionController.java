package com.faultai.controller;

import com.faultai.dto.semantic.RecognitionRequest;
import com.faultai.dto.semantic.RecognitionResponse;
import com.faultai.service.ai.AiSemanticRecognitionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
public class AiRecognitionController {
    private final AiSemanticRecognitionService recognitionService;

    public AiRecognitionController(AiSemanticRecognitionService recognitionService) {
        this.recognitionService = recognitionService;
    }

    @PostMapping("/recognize")
    @ResponseStatus(HttpStatus.OK)
    public RecognitionResponse recognize(@Valid @RequestBody RecognitionRequest request) {
        return recognitionService.recognize(request.document());
    }
}
