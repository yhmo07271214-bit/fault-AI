package com.faultai.service;

import com.faultai.dto.UploadedFileResponse;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** Receives a Word file only; document parsing intentionally belongs to a future batch. */
@Service
public class FileUploadService {
    private static final String DOCX_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    public UploadedFileResponse receiveDocx(MultipartFile file) {
        validateDocx(file);
        String filename = file.getOriginalFilename();
        String contentType = file.getContentType();
        if (contentType != null && !contentType.isBlank() && !DOCX_CONTENT_TYPE.equalsIgnoreCase(contentType)) {
            throw new IllegalArgumentException("文件 MIME 类型不是 .docx。请重新选择 Word 文件。");
        }

        return new UploadedFileResponse(UUID.randomUUID().toString(), filename, file.getSize(), contentType);
    }

    public void validateDocx(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择非空的 .docx 文件。");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".docx")) {
            throw new IllegalArgumentException("仅支持 .docx 格式的 Word 文件。");
        }
    }
}
