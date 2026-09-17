package com.faultai.service;

public class DocumentParseException extends RuntimeException {
    public DocumentParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
