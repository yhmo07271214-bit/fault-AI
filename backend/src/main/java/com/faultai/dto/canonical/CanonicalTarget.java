package com.faultai.dto.canonical;

import java.util.List;

public record CanonicalTarget(String type, String id, List<String> candidateTargets) {}
