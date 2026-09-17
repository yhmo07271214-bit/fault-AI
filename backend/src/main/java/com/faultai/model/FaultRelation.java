package com.faultai.model;

/** Placeholder model for a future evidence-backed relationship. */
public record FaultRelation(String sourceId, String relationType, String targetId, SourceLocation sourceEvidence) {}
