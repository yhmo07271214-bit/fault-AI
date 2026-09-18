package com.faultai.controller;

import com.faultai.dto.semantic.RecognitionRequest;
import com.faultai.dto.semantic.RecognitionResponse;
import com.faultai.service.ai.AiSemanticRecognitionService;
import com.faultai.dto.vision.VisionRecognitionResponse;
import com.faultai.service.ai.VisionSemanticRecognitionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/ai")
public class AiRecognitionController {
    private final AiSemanticRecognitionService recognitionService;
    private final VisionSemanticRecognitionService visionRecognitionService;

    public AiRecognitionController(AiSemanticRecognitionService recognitionService, VisionSemanticRecognitionService visionRecognitionService) {
        this.recognitionService = recognitionService;
        this.visionRecognitionService = visionRecognitionService;
    }

    @PostMapping("/recognize")
    @ResponseStatus(HttpStatus.OK)
    public RecognitionResponse recognize(@Valid @RequestBody RecognitionRequest request) {
        return recognitionService.recognize(request.document());
    }

    @PostMapping(value = "/recognize-image", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.OK)
    public VisionRecognitionResponse recognizeImage(@RequestParam("file") MultipartFile file) {
        return visionRecognitionService.recognize(file);
    }
}
