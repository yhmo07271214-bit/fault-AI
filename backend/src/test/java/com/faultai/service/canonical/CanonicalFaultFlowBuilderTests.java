package com.faultai.service.canonical;

import com.faultai.dto.document.DocumentBlock;
import com.faultai.dto.document.ParsedDocumentResponse;
import com.faultai.dto.document.RawMergeInfo;
import com.faultai.dto.document.TableBlock;
import com.faultai.dto.document.TableCell;
import com.faultai.dto.document.TableRow;
import com.faultai.dto.semantic.BranchTarget;
import com.faultai.dto.semantic.DocumentSummary;
import com.faultai.dto.semantic.Evidence;
import com.faultai.dto.semantic.FaultSemanticDraft;
import com.faultai.dto.semantic.LogicalStep;
import com.faultai.dto.semantic.SemanticAction;
import com.faultai.dto.semantic.SemanticBranch;
import com.faultai.dto.semantic.SemanticDecision;
import com.faultai.service.ai.SemanticDraftValidator;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CanonicalFaultFlowBuilderTests {
    private final CanonicalFaultFlowBuilder builder = new CanonicalFaultFlowBuilder(new SemanticDraftValidator(), new CanonicalFaultFlowValidator());

    @Test
    void materializesOneDerivedStepPerTransitionBranchAndIsDeterministic() {
        var first = builder.build(branchWithTransitionDraft(), document());
        var second = builder.build(branchWithTransitionDraft(), document());
        var third = builder.build(branchWithTransitionDraft(), document());

        assertThat(first.fingerprint()).isEqualTo(second.fingerprint()).isEqualTo(third.fingerprint());
        assertThat(first.steps()).hasSize(3);
        assertThat(first.steps().stream().filter(step -> step.derived())).singleElement()
                .satisfies(step -> assertThat(step.action().text()).contains("重新插接网线；通信检查"));
        assertThat(first.ends()).hasSize(1);
        assertThat(first.steps().stream().flatMap(step -> step.branches().stream()).allMatch(branch -> branch.target() != null)).isTrue();
    }

    @Test
    void foldsSinglePathPureActionIntoItsTargetVariant() {
        var flow = builder.build(pureActionDraft(), document());

        assertThat(flow.steps()).singleElement().satisfies(step -> {
            assertThat(step.derived()).isTrue();
            assertThat(step.action().text()).contains("重新插接连接器；通信检查");
            assertThat(step.decision().type()).isEqualTo("yesNo");
        });
    }

    @Test
    void preservesCyclesWithoutRepeatedDerivedMaterialization() {
        var flow = builder.build(cyclicTransitionDraft(), document());

        assertThat(flow.steps()).hasSize(2);
        assertThat(flow.steps().stream().filter(step -> step.derived())).hasSize(1);
        assertThat(flow.steps().stream().flatMap(step -> step.branches().stream())
                .anyMatch(branch -> branch.target().id().equals(flow.entryStepId()))).isTrue();
    }

    private FaultSemanticDraft branchWithTransitionDraft() {
        Evidence first = new Evidence("t0-r0-c0", "检查连接状态");
        Evidence second = new Evidence("t0-r1-c0", "通信检查");
        LogicalStep target = new LogicalStep("STEP-T0-R1-C0", null, "2", null,
                new SemanticAction("通信检查", List.of(second)), new SemanticDecision("yesNo", "通信正常", null, List.of(second)),
                List.of(new SemanticBranch("完成", null, new BranchTarget("end", null, "结束检查", List.of()), List.of(second), 0.9, List.of())), List.of(), 0.9, List.of());
        LogicalStep source = new LogicalStep("STEP-T0-R0-C0", null, "1", null,
                new SemanticAction("检查连接状态", List.of(first)), new SemanticDecision("choice", "连接状态", null, List.of(first)),
                List.of(
                        new SemanticBranch("正常", null, new BranchTarget("step", "STEP-T0-R1-C0", null, List.of()), List.of(first), 0.9, List.of()),
                        new SemanticBranch("不亮", new SemanticAction("重新插接网线", List.of(first)), new BranchTarget("step", "STEP-T0-R1-C0", null, List.of()), List.of(first), 0.9, List.of())
                ), List.of(), 0.9, List.of());
        return new FaultSemanticDraft(new DocumentSummary(null, null), List.of(source, target), List.of());
    }

    private FaultSemanticDraft pureActionDraft() {
        Evidence first = new Evidence("t0-r0-c0", "重新插接连接器");
        Evidence second = new Evidence("t0-r1-c0", "通信检查");
        LogicalStep target = new LogicalStep("STEP-T0-R1-C0", null, "2", null,
                new SemanticAction("通信检查", List.of(second)), new SemanticDecision("yesNo", "通信正常", null, List.of(second)),
                List.of(new SemanticBranch("完成", null, new BranchTarget("end", null, "结束检查", List.of()), List.of(second), 0.9, List.of())), List.of(), 0.9, List.of());
        LogicalStep pure = new LogicalStep("STEP-T0-R0-C0", null, "1", null,
                new SemanticAction("重新插接连接器", List.of(first)), new SemanticDecision("none", null, null, List.of()),
                List.of(new SemanticBranch("继续", null, new BranchTarget("step", "STEP-T0-R1-C0", null, List.of()), List.of(first), 0.9, List.of())), List.of(), 0.9, List.of());
        return new FaultSemanticDraft(new DocumentSummary(null, null), List.of(pure, target), List.of());
    }

    private FaultSemanticDraft cyclicTransitionDraft() {
        Evidence first = new Evidence("t0-r0-c0", "检查连接状态");
        Evidence second = new Evidence("t0-r1-c0", "通信检查");
        LogicalStep secondStep = new LogicalStep("STEP-T0-R1-C0", null, "2", null,
                new SemanticAction("通信检查", List.of(second)), new SemanticDecision("yesNo", "通信正常", null, List.of(second)),
                List.of(
                        new SemanticBranch("重试", null, new BranchTarget("step", "STEP-T0-R0-C0", null, List.of()), List.of(second), 0.9, List.of()),
                        new SemanticBranch("结束", null, new BranchTarget("end", null, "结束检查", List.of()), List.of(second), 0.9, List.of())
                ), List.of(), 0.9, List.of());
        LogicalStep firstStep = new LogicalStep("STEP-T0-R0-C0", null, "1", null,
                new SemanticAction("检查连接状态", List.of(first)), new SemanticDecision("choice", "连接状态", null, List.of(first)),
                List.of(
                        new SemanticBranch("不亮", new SemanticAction("恢复连接", List.of(first)), new BranchTarget("step", "STEP-T0-R1-C0", null, List.of()), List.of(first), 0.9, List.of()),
                        new SemanticBranch("终止", null, new BranchTarget("end", null, "停止检查", List.of()), List.of(first), 0.9, List.of())
                ), List.of(), 0.9, List.of());
        return new FaultSemanticDraft(new DocumentSummary(null, null), List.of(firstStep, secondStep), List.of());
    }

    private ParsedDocumentResponse document() {
        TableCell first = new TableCell("t0-r0-c0", 0, 0, "重新插接连接器", List.of("重新插接连接器"), 1, 1, false, new RawMergeInfo(null, null, null));
        TableCell second = new TableCell("t0-r1-c0", 1, 0, "通信检查", List.of("通信检查"), 1, 1, false, new RawMergeInfo(null, null, null));
        TableBlock table = new TableBlock("t-000", 0, 0, 2, 1, List.of(new TableRow(0, List.of(first)), new TableRow(1, List.of(second))));
        return new ParsedDocumentResponse("document", "sample.docx", 0, 1, List.<DocumentBlock>of(table));
    }
}
