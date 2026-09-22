package com.faultai.service.ai;

/** Indicates an invalid required classpath prompt resource. */
public final class PromptConfigurationException extends IllegalStateException {
    public PromptConfigurationException(String message) {
        super(message);
    }

    public PromptConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}
