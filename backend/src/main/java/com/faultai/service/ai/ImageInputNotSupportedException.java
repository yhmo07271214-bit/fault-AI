package com.faultai.service.ai;

/** Deliberate capability error; callers must not silently replace vision with OCR. */
public class ImageInputNotSupportedException extends AiServiceException {
    public ImageInputNotSupportedException() { super("CURRENT_MODEL_DOES_NOT_SUPPORT_IMAGE_INPUT"); }
}
