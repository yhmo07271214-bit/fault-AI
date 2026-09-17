package com.faultai.dto.canonical;

import java.util.List;

public record CanonicalAction(String text, List<CanonicalComponent> components) {}
