package com.faultai.controller;

import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.service.DocumentParserService;
import com.faultai.service.FileUploadService;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/documents")
public class DocumentController {
    private final FileUploadService fileUploadService;
    private final DocumentParserService documentParserService;

    public DocumentController(FileUploadService fileUploadService, DocumentParserService documentParserService) {
        this.fileUploadService = fileUploadService;
        this.documentParserService = documentParserService;
    }

    @PostMapping("/parse")
    @ResponseStatus(HttpStatus.CREATED)
    public ParsedDocumentResponse parse(@RequestParam("file") MultipartFile file) throws IOException {
        fileUploadService.validateDocx(file);
        return documentParserService.parse(file.getOriginalFilename(), file.getBytes());
    }
}
