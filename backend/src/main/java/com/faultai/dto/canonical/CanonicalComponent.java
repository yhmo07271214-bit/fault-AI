package com.faultai.dto.canonical;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record CanonicalComponent(String type, String text, List<Evidence> sourceRefs) {}
