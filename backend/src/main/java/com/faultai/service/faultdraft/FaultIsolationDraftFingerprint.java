package com.faultai.service.faultdraft;

import com.faultai.dto.faultdraft.FaultAnswerLinkDraft;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.faultdraft.IsolationProcedureEndDraft;
import com.faultai.dto.faultdraft.IsolationStepDraft;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;

/** Stable digest of the structural XSD-aligned content, intentionally excluding review-message prose. */
public final class FaultIsolationDraftFingerprint {
    private FaultIsolationDraftFingerprint() {}

    public static String create(FaultIsolationDraft draft) {
        StringBuilder value = new StringBuilder("entry=").append(nullSafe(draft.entryStepId()));
        draft.isolationSteps().stream().sorted(Comparator.comparing(IsolationStepDraft::id)).forEach(step -> {
            value.append("|step=").append(step.id()).append(':').append(step.sourceSemanticStepId());
            step.actions().forEach(action -> value.append("|action=").append(nullSafe(action.text())));
            if (step.question() != null) value.append("|question=").append(step.question().sourceType()).append(':').append(nullSafe(step.question().text()));
            if (step.answer() != null) {
                value.append("|answer=").append(step.answer().type());
                appendLink(value, "yes", step.answer().yesAnswer());
                appendLink(value, "no", step.answer().noAnswer());
                if (step.answer().choices() != null) step.answer().choices().forEach(choice -> appendLink(value, "choice", choice));
            }
        });
        draft.procedureEnds().stream().sorted(Comparator.comparing(IsolationProcedureEndDraft::id)).forEach(end -> {
            value.append("|end=").append(end.id()).append(':').append(end.sourceSemanticStepId()).append(':').append(end.sourceBranchIndex());
            end.actions().forEach(action -> value.append(':').append(nullSafe(action.text())));
        });
        draft.reviewIssues().stream().filter(issue -> "TARGET_UNRESOLVED".equals(issue.code()))
                .sorted(Comparator.comparing(issue -> nullSafe(issue.sourceSemanticStepId()) + ":" + issue.branchIndex()))
                .forEach(issue -> value.append("|unresolved=").append(nullSafe(issue.sourceSemanticStepId())).append(':')
                        .append(issue.branchIndex()).append(':').append(String.join(",", issue.candidateTargetIds())));
        return sha256(value.toString());
    }

    private static void appendLink(StringBuilder value, String name, FaultAnswerLinkDraft link) {
        if (link == null) return;
        value.append('|').append(name).append('=').append(nullSafe(link.sourceCondition())).append('>')
                .append(link.targetType()).append(':').append(nullSafe(link.targetRefId())).append(':')
                .append(link.candidateStepIds() == null ? "" : String.join(",", link.candidateStepIds()));
    }

    private static String sha256(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte item : bytes) hex.append(String.format("%02x", item));
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("无法生成 Fault Isolation Draft fingerprint。", exception);
        }
    }

    private static String nullSafe(String value) { return value == null ? "<null>" : value; }
}
