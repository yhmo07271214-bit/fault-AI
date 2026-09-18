package com.faultai.dto.vision;

/** Normalized (0–1) evidence rectangle in the uploaded image. */
public record VisionSourceRegion(String id, double x, double y, double width, double height,
                                 String regionType, String sourceText, String shapeType) {}
