package com.faultai.dto.canonical;

import com.faultai.dto.semantic.Evidence;
import java.util.List;
import com.faultai.dto.semantic.SemanticIssueSummary;

public record CanonicalBranch(String id, String condition, CanonicalTarget target, List<Evidence> sourceRefs, Double confidence, String reviewStatus, List<SemanticIssueSummary> reviewIssues) {}
