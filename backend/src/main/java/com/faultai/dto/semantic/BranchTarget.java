package com.faultai.dto.semantic;

/** A formal branch destination: an existing logical step or an explicit terminal outcome. */
public record BranchTarget(String type, String stepId, String text) {}
