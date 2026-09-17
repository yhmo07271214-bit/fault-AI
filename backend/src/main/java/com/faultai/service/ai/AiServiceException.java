package com.faultai.service.ai;

public class AiServiceException extends RuntimeException {
    public AiServiceException(String message, Throwable cause) { super(message, cause); }
    public AiServiceException(String message) { super(message); }
}
