package com.faultai.dto;

public record UploadedFileResponse(String uploadId, String originalFilename, long size, String contentType) {}
