package com.faultai.service.ai;

import com.faultai.dto.semantic.SemanticIssue;
import java.util.Set;
import org.springframework.util.StringUtils;

/** Classifies structured issue codes; never derives severity from the human message. */
public final class SemanticIssuePolicy {
    private static final Set<String> BLOCKING_CODES = Set.of(
            "TRANSITION_ACTION_AMBIGUOUS", "TRANSITION_ACTION_UNRESOLVED", "BRANCH_CONDITION_AMBIGUOUS", "BRANCH_CONDITION_MISSING", "TARGET_STEP_UNRESOLVED",
            "STEP_BUSINESS_CONFLICT", "DUPLICATE_BUSINESS_STEP", "TOPOLOGY_ACTION_INCOMPLETE");
    private static final Set<String> KNOWN_NON_BLOCKING_CODES = Set.of(
            "AUXILIARY_CONTEXT_PRESERVED", "LOW_CONFIDENCE", "SOURCE_FORMAT_NORMALIZED", "TOPOLOGY_CYCLE",
            "TOPOLOGY_MULTIPLE_ENTRIES", "TOPOLOGY_NO_REACHABLE_END", "TOPOLOGY_ISOLATED_STEP",
            "TRANSITION_ACTION_TARGET_REFERENCE");

    private SemanticIssuePolicy() {}

    /** Whether a provider-returned issue code has an existing policy classification. */
    public static boolean isSupportedCode(String code) {
        if (!StringUtils.hasText(code)) return false;
        return BLOCKING_CODES.contains(code) || KNOWN_NON_BLOCKING_CODES.contains(code)
                || "UNCLASSIFIED_SEMANTIC_ISSUE".equals(code);
    }

    public static SemanticIssue effective(SemanticIssue issue) {
        if (issue == null || !StringUtils.hasText(issue.code()) || !StringUtils.hasText(issue.message())) {
            return new SemanticIssue("UNCLASSIFIED_SEMANTIC_ISSUE", "blocking", "Semantic issue 缺少 code 或 message，无法安全归类。");
        }
        if (BLOCKING_CODES.contains(issue.code())) return new SemanticIssue(issue.code(), "blocking", issue.message());
        if (KNOWN_NON_BLOCKING_CODES.contains(issue.code())) {
            String severity = "info".equals(issue.severity()) ? "info" : "warning";
            return new SemanticIssue(issue.code(), severity, issue.message());
        }
        return new SemanticIssue("UNCLASSIFIED_SEMANTIC_ISSUE", "blocking", issue.message());
    }

    public static boolean isBlocking(SemanticIssue issue) { return "blocking".equals(effective(issue).severity()); }
}
