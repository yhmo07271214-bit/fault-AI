package com.faultai.dto.semantic;

import java.util.List;

/** The device, component, location, or test object acted on by a logical step. */
public record SemanticSubject(String text, List<Evidence> evidence) {}
