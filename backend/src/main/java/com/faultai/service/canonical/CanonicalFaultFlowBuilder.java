package com.faultai.service.canonical;

import com.faultai.dto.canonical.CanonicalAction;
import com.faultai.dto.canonical.CanonicalBranch;
import com.faultai.dto.canonical.CanonicalComponent;
import com.faultai.dto.canonical.CanonicalDecision;
import com.faultai.dto.canonical.CanonicalDerivation;
import com.faultai.dto.canonical.CanonicalEnd;
import com.faultai.dto.canonical.CanonicalFaultFlow;
import com.faultai.dto.canonical.CanonicalSourceMapEntry;
import com.faultai.dto.canonical.CanonicalStep;
import com.faultai.dto.canonical.CanonicalTarget;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.DocumentSummary;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticAction;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.service.ai.SemanticDraftValidator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Pure deterministic conversion from a validated Semantic Draft to Canonical Fault Flow. */
@Service
public class CanonicalFaultFlowBuilder {
    private final SemanticDraftValidator semanticDraftValidator;
    private final CanonicalFaultFlowValidator canonicalValidator;

    public CanonicalFaultFlowBuilder(SemanticDraftValidator semanticDraftValidator, CanonicalFaultFlowValidator canonicalValidator) {
        this.semanticDraftValidator = semanticDraftValidator;
        this.canonicalValidator = canonicalValidator;
    }

    public CanonicalFaultFlow build(FaultSemanticDraft draft, ParsedDocumentResponse document) {
        SemanticDraftValidator.ValidationResult semanticValidation = semanticDraftValidator.validate(draft, document);
        if (semanticValidation.hasErrors()) {
            throw new CanonicalBuildException("Semantic Draft 未通过校验，禁止生成 Canonical Fault Flow。", semanticValidation.errors());
        }
        if (draft.steps().isEmpty()) {
            throw new CanonicalBuildException("Semantic Draft 没有可转换的 Logical Step。", List.of("steps 不能为空。"));
        }
        BuildState state = new BuildState(draft, semanticValidation.issueSummaries());
        LogicalStep entryLogicalStep = draft.steps().get(0);
        CanonicalTarget entry = state.resolveStep(entryLogicalStep.id(), List.of(), new LinkedHashSet<>());
        if (!"step".equals(entry.type())) {
            throw new CanonicalBuildException("首个有效 Logical Step 折叠后未形成 Canonical Step。", List.of("entryStepId 必须指向 Canonical Step。"));
        }
        CanonicalFaultFlow flow = state.toFlow(entry.id());
        canonicalValidator.validate(flow);
        return flow;
    }

    private static final class BuildState {
        private final Map<String, LogicalStep> semanticSteps = new LinkedHashMap<>();
        private final Map<String, MutableStep> variants = new LinkedHashMap<>();
        private final Map<String, CanonicalEnd> ends = new LinkedHashMap<>();
        private final List<String> issues = new ArrayList<>();
        private final DocumentSummary documentSummary;
        private final List<com.faultai.dto.semantic.SemanticIssueSummary> reviewIssues;

        private BuildState(FaultSemanticDraft draft, List<com.faultai.dto.semantic.SemanticIssueSummary> issueSummaries) {
            documentSummary = draft.documentSummary();
            reviewIssues = issueSummaries.stream().filter(item -> "blocking".equals(item.severity())).toList();
            for (LogicalStep step : draft.steps()) semanticSteps.put(step.id(), step);
        }

        private CanonicalTarget resolveStep(String logicalStepId, List<PrefixAction> prefixes, Set<String> pureVisiting) {
            LogicalStep step = semanticSteps.get(logicalStepId);
            if (step == null) throw fail("找不到目标 Logical Step：" + logicalStepId + "。", List.of());
            if ("none".equals(step.decision().type())) {
                if (step.branches().size() != 1) {
                    throw fail("纯动作 Logical Step 无法确定性折叠。", List.of("Step " + step.id() + " 的 decision.none 必须且只能有一个 Branch。"));
                }
                if (!pureVisiting.add(step.id())) {
                    throw fail("检测到仅由纯动作 Logical Step 组成的闭环。", List.of("无法物化为合法 Canonical Fault Flow。"));
                }
                List<PrefixAction> nextPrefixes = new ArrayList<>(prefixes);
                nextPrefixes.add(PrefixAction.pureAction(step));
                CanonicalTarget result = resolveBranch(step, 0, step.branches().get(0), nextPrefixes, pureVisiting);
                pureVisiting.remove(step.id());
                return result;
            }
            return new CanonicalTarget("step", materializeStep(step, prefixes), List.of());
        }

        private CanonicalTarget resolveBranch(
                LogicalStep owner,
                int branchIndex,
                SemanticBranch branch,
                List<PrefixAction> prefixes,
                Set<String> pureVisiting
        ) {
            List<PrefixAction> nextPrefixes = new ArrayList<>(prefixes);
            String semanticBranchId = semanticBranchId(owner.id(), branchIndex);
            if (branch.transitionAction() != null) {
                nextPrefixes.add(PrefixAction.transitionAction(semanticBranchId, branch.transitionAction()));
            }
            if ("step".equals(branch.target().type()) && semanticSteps.containsKey(branch.target().stepId())) {
                return resolveStep(branch.target().stepId(), nextPrefixes, new LinkedHashSet<>(pureVisiting));
            }
            if ("step".equals(branch.target().type()) || "unresolved".equals(branch.target().type())) {
                List<String> candidates = "unresolved".equals(branch.target().type()) ? branch.target().candidateStepIds() : List.of(branch.target().stepId());
                return new CanonicalTarget("unresolved", null, candidates == null ? List.of() : candidates);
            }
            return new CanonicalTarget("end", materializeEnd(owner, branchIndex, branch, nextPrefixes), List.of());
        }

        private String materializeStep(LogicalStep step, List<PrefixAction> prefixes) {
            String prefixKey = prefixes.stream().map(PrefixAction::key).reduce((left, right) -> left + "|" + right).orElse("BASE");
            String variantKey = step.id() + "|" + prefixKey;
            MutableStep existing = variants.get(variantKey);
            if (existing != null) return existing.id;

            String baseId = "CSTEP-" + step.id();
            boolean derived = !prefixes.isEmpty();
            String id = derived ? baseId + "-DERIVED-" + shortHash(prefixKey) : baseId;
            List<CanonicalComponent> components = new ArrayList<>();
            for (PrefixAction prefix : prefixes) components.add(prefix.component());
            components.addAll(baseAction(step).components());
            CanonicalDerivation derivation = derived ? derivation(baseId, prefixes) : null;
            List<com.faultai.dto.semantic.SemanticIssueSummary> stepReviews = new ArrayList<>(reviewIssues.stream()
                    .filter(item -> step.id().equals(item.stepId()) && item.branchIndex() == null).toList());
            stepReviews.addAll(reviewsForPrefixes(prefixes));
            MutableStep created = new MutableStep(id, step, derived, derivation, new CanonicalAction(joinComponents(components), List.copyOf(components)), allStepEvidence(step), stepReviews);
            variants.put(variantKey, created);

            created.decision = decision(step);
            for (int index = 0; index < step.branches().size(); index++) {
                SemanticBranch branch = step.branches().get(index);
                CanonicalTarget target = resolveBranch(step, index, branch, List.of(), new LinkedHashSet<>());
                List<com.faultai.dto.semantic.SemanticIssueSummary> branchReviews = reviewsFor(step.id(), index);
                created.branches.add(new CanonicalBranch("CBRANCH-" + id + "-B" + index, branch.condition(), target, branchEvidence(branch), branch.confidence(),
                        branchReviews.isEmpty() ? "READY" : "REVIEW_REQUIRED", branchReviews));
            }
            return id;
        }

        private String materializeEnd(LogicalStep owner, int branchIndex, SemanticBranch branch, List<PrefixAction> prefixes) {
            String id = "CEND-" + owner.id() + "-B" + branchIndex;
            if (ends.containsKey(id)) return id;
            List<CanonicalComponent> components = new ArrayList<>();
            for (PrefixAction prefix : prefixes) components.add(prefix.component());
            components.add(new CanonicalComponent("endText", branch.target().text(), branchEvidence(branch)));
            ends.put(id, new CanonicalEnd(id, joinComponents(components), List.copyOf(components), semanticBranchId(owner.id(), branchIndex), allEvidence(components)));
            return id;
        }

        private CanonicalAction baseAction(LogicalStep step) {
            String subject = step.subject() == null ? null : step.subject().text();
            String action = step.action() == null ? null : step.action().text();
            List<CanonicalComponent> components = new ArrayList<>();
            if (StringUtils.hasText(subject)) components.add(new CanonicalComponent("subject", subject, step.subject().evidence()));
            if (StringUtils.hasText(action)) components.add(new CanonicalComponent("action", action, step.action().evidence()));
            if (!StringUtils.hasText(action) && StringUtils.hasText(subject)) {
                issues.add("Step " + step.id() + " 仅识别到 subject，缺少明确 action。");
            }
            String text = StringUtils.hasText(subject) && StringUtils.hasText(action) && !action.contains(subject)
                    ? subject + "：" + action : StringUtils.hasText(action) ? action : subject;
            return new CanonicalAction(text, List.copyOf(components));
        }

        private CanonicalDecision decision(LogicalStep step) {
            String question = step.decision().question();
            String criterion = step.decision().criterion();
            String questionText = StringUtils.hasText(question) ? question : criterion;
            if (!StringUtils.hasText(questionText)) {
                questionText = step.branches().stream().map(SemanticBranch::condition).reduce((left, right) -> left + " / " + right).orElse("");
                issues.add("Step " + step.id() + " 源数据未提供明确 Question/criterion，Canonical questionText 由 Branch 条件确定性生成。");
            }
            return new CanonicalDecision(step.decision().type(), questionText, question, criterion);
        }

        private CanonicalDerivation derivation(String baseId, List<PrefixAction> prefixes) {
            PrefixAction source = prefixes.get(0);
            return new CanonicalDerivation(source.type, baseId, source.sourceBranchId, source.text, source.evidence);
        }

        private CanonicalFaultFlow toFlow(String entryStepId) {
            List<CanonicalStep> steps = variants.values().stream().map(MutableStep::freeze)
                    .sorted(Comparator.comparing(CanonicalStep::id)).toList();
            List<CanonicalEnd> canonicalEnds = ends.values().stream().sorted(Comparator.comparing(CanonicalEnd::id)).toList();
            List<CanonicalSourceMapEntry> sourceMap = new ArrayList<>();
            for (CanonicalStep step : steps) {
                sourceMap.add(new CanonicalSourceMapEntry(step.id(), step.sourceLogicalStepId(),
                        step.derivation() == null ? null : step.derivation().sourceBranchId(), step.sourceRefs()));
            }
            for (CanonicalEnd end : canonicalEnds) {
                String sourceLogicalId = end.id().substring("CEND-".length(), end.id().lastIndexOf("-B"));
                sourceMap.add(new CanonicalSourceMapEntry(end.id(), sourceLogicalId, end.sourceBranchId(), end.sourceRefs()));
            }
            sourceMap.sort(Comparator.comparing(CanonicalSourceMapEntry::canonicalId));
            String fingerprint = CanonicalFingerprint.create(entryStepId, steps, canonicalEnds);
            String status = reviewIssues.isEmpty() ? "READY" : "REVIEW_REQUIRED";
            return new CanonicalFaultFlow(documentSummary, entryStepId, steps, canonicalEnds, List.copyOf(issues), List.copyOf(sourceMap), fingerprint, status, reviewIssues);
        }

        private List<com.faultai.dto.semantic.SemanticIssueSummary> reviewsFor(String stepId, int branchIndex) {
            return reviewIssues.stream().filter(item -> stepId.equals(item.stepId()) && Integer.valueOf(branchIndex).equals(item.branchIndex())).toList();
        }

        private List<com.faultai.dto.semantic.SemanticIssueSummary> reviewsForPrefixes(List<PrefixAction> prefixes) {
            List<com.faultai.dto.semantic.SemanticIssueSummary> result = new ArrayList<>();
            for (PrefixAction prefix : prefixes) {
                if (!prefix.sourceBranchId.startsWith("SBRANCH-")) continue;
                String source = prefix.sourceBranchId.substring("SBRANCH-".length());
                int separator = source.lastIndexOf("-B");
                if (separator < 1) continue;
                try {
                    result.addAll(reviewsFor(source.substring(0, separator), Integer.parseInt(source.substring(separator + 2))));
                } catch (NumberFormatException ignored) {
                    // A malformed source reference is structural only when the builder cannot materialize it.
                }
            }
            return List.copyOf(result);
        }

        private static String semanticBranchId(String stepId, int index) { return "SBRANCH-" + stepId + "-B" + index; }

        private static List<Evidence> branchEvidence(SemanticBranch branch) {
            List<Evidence> result = new ArrayList<>(branch.evidence());
            if (branch.transitionAction() != null) result.addAll(branch.transitionAction().evidence());
            return distinctEvidence(result);
        }

        private static List<Evidence> allStepEvidence(LogicalStep step) {
            List<Evidence> result = new ArrayList<>();
            if (step.subject() != null) result.addAll(step.subject().evidence());
            if (step.action() != null) result.addAll(step.action().evidence());
            result.addAll(step.decision().evidence());
            for (SemanticBranch branch : step.branches()) result.addAll(branchEvidence(branch));
            return distinctEvidence(result);
        }

        private static List<Evidence> allEvidence(List<CanonicalComponent> components) {
            List<Evidence> result = new ArrayList<>();
            for (CanonicalComponent component : components) result.addAll(component.sourceRefs());
            return distinctEvidence(result);
        }

        private static List<Evidence> distinctEvidence(List<Evidence> evidence) {
            Map<String, Evidence> result = new LinkedHashMap<>();
            for (Evidence item : evidence) result.putIfAbsent(item.cellId() + "\u0000" + item.sourceText(), item);
            return List.copyOf(result.values());
        }

        private static String joinComponents(List<CanonicalComponent> components) {
            return components.stream().map(CanonicalComponent::text).filter(StringUtils::hasText).reduce((left, right) -> left + "；" + right).orElse("");
        }

        private static CanonicalBuildException fail(String message, List<String> issues) { return new CanonicalBuildException(message, issues); }
    }

    private static final class MutableStep {
        private final String id;
        private final LogicalStep source;
        private final boolean derived;
        private final CanonicalDerivation derivation;
        private final CanonicalAction action;
        private final List<Evidence> sourceRefs;
        private final List<com.faultai.dto.semantic.SemanticIssueSummary> reviewIssues;
        private CanonicalDecision decision;
        private final List<CanonicalBranch> branches = new ArrayList<>();

        private MutableStep(String id, LogicalStep source, boolean derived, CanonicalDerivation derivation, CanonicalAction action, List<Evidence> sourceRefs, List<com.faultai.dto.semantic.SemanticIssueSummary> reviewIssues) {
            this.id = id; this.source = source; this.derived = derived; this.derivation = derivation; this.action = action; this.sourceRefs = sourceRefs; this.reviewIssues = reviewIssues;
        }

        private CanonicalStep freeze() {
            return new CanonicalStep(id, source.id(), derived, derivation, action, decision, List.copyOf(branches), sourceRefs, source.confidence(),
                    reviewIssues.isEmpty() ? "READY" : "REVIEW_REQUIRED", reviewIssues);
        }
    }

    private static final class PrefixAction {
        private final String type;
        private final String text;
        private final String sourceBranchId;
        private final List<Evidence> evidence;
        private final String key;

        private PrefixAction(String type, String text, String sourceBranchId, List<Evidence> evidence, String key) {
            this.type = type; this.text = text; this.sourceBranchId = sourceBranchId; this.evidence = evidence; this.key = key;
        }

        private static PrefixAction transitionAction(String sourceBranchId, SemanticAction action) {
            String refs = action.evidence().stream().map(Evidence::cellId).sorted().reduce((left, right) -> left + "," + right).orElse("none");
            return new PrefixAction("transitionAction", action.text(), sourceBranchId, action.evidence(), "TA|" + sourceBranchId + "|" + refs);
        }

        private static PrefixAction pureAction(LogicalStep step) {
            String refs = step.action().evidence().stream().map(Evidence::cellId).sorted().reduce((left, right) -> left + "," + right).orElse("none");
            String text = step.subject() != null && StringUtils.hasText(step.subject().text()) && !step.action().text().contains(step.subject().text())
                    ? step.subject().text() + "：" + step.action().text() : step.action().text();
            return new PrefixAction("pureAction", text, "SSTEP-" + step.id(), step.action().evidence(), "PURE|" + step.id() + "|" + refs);
        }

        private String key() { return key; }
        private CanonicalComponent component() { return new CanonicalComponent(type, text, evidence); }
    }

    private static String shortHash(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int index = 0; index < 6; index++) hex.append(String.format("%02x", bytes[index]));
            return hex.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("无法生成稳定派生 Step ID。", exception);
        }
    }
}
