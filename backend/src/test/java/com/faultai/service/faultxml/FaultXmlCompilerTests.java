package com.faultai.service.faultxml;

import static org.assertj.core.api.Assertions.assertThat;

import com.faultai.dto.faultdraft.FaultActionDraft;
import com.faultai.dto.faultdraft.FaultAnswerDraft;
import com.faultai.dto.faultdraft.FaultAnswerLinkDraft;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.faultdraft.FaultQuestionDraft;
import com.faultai.dto.faultdraft.IsolationProcedureEndDraft;
import com.faultai.dto.faultdraft.IsolationStepDraft;
import com.faultai.dto.semantic.DocumentSummary;
import java.util.List;
import org.junit.jupiter.api.Test;

class FaultXmlCompilerTests {
    private final FaultXmlDraftValidator validator = new FaultXmlDraftValidator();
    private final FaultXmlCompiler compiler = new FaultXmlCompiler();

    @Test void compilesYesNoInFixedOrder() {
        String xml = compiler.compile(validYesNo());
        assertThat(xml).contains("<?xml version=\"1.0\" encoding=\"UTF-8\"?>", "<yesAnswer nextActionRefId=\"FEND-YES\"/>", "<noAnswer nextActionRefId=\"FEND-NO\"/>");
        assertThat(xml.indexOf("yesAnswer")).isLessThan(xml.indexOf("noAnswer"));
    }
    @Test void compilesChoicesInDraftOrder() {
        FaultIsolationDraft draft = draft(List.of(step("FSTEP-1", choices(link("红灯亮", "FEND-YES", "END"), link("黄灯闪烁", "FEND-NO", "END")))), ends());
        String xml = compiler.compile(draft);
        assertThat(xml).contains("<listOfChoices>", "<choice nextActionRefId=\"FEND-YES\">红灯亮</choice>");
        assertThat(xml.indexOf("红灯亮")).isLessThan(xml.indexOf("黄灯闪烁"));
    }
    @Test void preservesMultipleActionsInOrder() {
        IsolationStepDraft step = new IsolationStepDraft("FSTEP-1", "S1", List.of(action("动作一"), action("动作二")), question(), yesNo(link(null, "FEND-YES", "END"), link(null, "FEND-NO", "END")), "READY", List.of(), List.of());
        String xml = compiler.compile(draft(List.of(step), ends()));
        assertThat(xml.indexOf("动作一")).isLessThan(xml.indexOf("动作二"));
    }
    @Test void compilesEndActionsWithoutSyntheticTitle() {
        String xml = compiler.compile(validYesNo());
        assertThat(xml).contains("<isolationProcedureEnd id=\"FEND-YES\">").contains("结束动作").doesNotContain("<title>");
    }
    @Test void escapesXmlSpecialCharacters() {
        IsolationStepDraft step = step("FSTEP-1", yesNo(link(null, "FEND-YES", "END"), link(null, "FEND-NO", "END")));
        step = new IsolationStepDraft(step.id(), step.sourceSemanticStepId(), List.of(action("A & B < C")), new FaultQuestionDraft("是否 \"正常\"？", "EXPLICIT_QUESTION", List.of()), step.answer(), "READY", List.of(), List.of());
        String xml = compiler.compile(draft(List.of(step), ends()));
        assertThat(xml).contains("A &amp; B &lt; C", "是否 \"正常\"？");
    }
    @Test void blocksReviewRequiredDraft() { assertThat(validator.validate(withStatus(validYesNo(), "REVIEW_REQUIRED"))).isNotEmpty(); }
    @Test void blocksUnknownTargetReference() {
        FaultIsolationDraft draft = draft(List.of(step("FSTEP-1", yesNo(link(null, "MISSING", "END"), link(null, "FEND-NO", "END")))), ends());
        assertThat(validator.validate(draft)).anyMatch(issue -> issue.contains("不存在 End"));
    }
    @Test void blocksUnresolvedTarget() {
        FaultIsolationDraft draft = draft(List.of(step("FSTEP-1", yesNo(link(null, null, "UNRESOLVED"), link(null, "FEND-NO", "END")))), ends());
        assertThat(validator.validate(draft)).anyMatch(issue -> issue.contains("Branch target 无效"));
    }
    @Test void blocksDuplicateIds() {
        FaultIsolationDraft draft = draft(List.of(step("FSTEP-1", yesNo(link(null, "FEND-YES", "END"), link(null, "FEND-NO", "END"))), step("FSTEP-1", yesNo(link(null, "FEND-YES", "END"), link(null, "FEND-NO", "END")))), ends());
        assertThat(validator.validate(draft)).anyMatch(issue -> issue.contains("ID 不唯一"));
    }
    @Test void permitsCyclesAsNormalIdReferences() {
        IsolationStepDraft one = step("FSTEP-1", choices(link("继续", "FSTEP-2", "STEP")));
        IsolationStepDraft two = step("FSTEP-2", choices(link("重试", "FSTEP-1", "STEP")));
        FaultIsolationDraft draft = draft(List.of(one, two), List.of());
        assertThat(validator.validate(draft)).isEmpty();
        assertThat(compiler.compile(draft)).contains("nextActionRefId=\"FSTEP-1\"", "nextActionRefId=\"FSTEP-2\"");
    }

    private FaultIsolationDraft validYesNo() { return draft(List.of(step("FSTEP-1", yesNo(link(null, "FEND-YES", "END"), link(null, "FEND-NO", "END")))), ends()); }
    private FaultIsolationDraft withStatus(FaultIsolationDraft value, String status) { return new FaultIsolationDraft(value.documentSummary(), value.entryStepId(), value.isolationSteps(), value.procedureEnds(), value.unmappedItems(), value.reviewIssues(), value.sourceMap(), status, value.fingerprint()); }
    private FaultIsolationDraft draft(List<IsolationStepDraft> steps, List<IsolationProcedureEndDraft> ends) { return new FaultIsolationDraft(new DocumentSummary("F-1", "测试"), steps.get(0).id(), steps, ends, List.of(), List.of(), List.of(), "READY", "test"); }
    private IsolationStepDraft step(String id, FaultAnswerDraft answer) { return new IsolationStepDraft(id, id, List.of(action("检查")), question(), answer, "READY", List.of(), List.of()); }
    private FaultQuestionDraft question() { return new FaultQuestionDraft("是否正常？", "EXPLICIT_QUESTION", List.of()); }
    private FaultActionDraft action(String text) { return new FaultActionDraft(text, List.of()); }
    private FaultAnswerDraft yesNo(FaultAnswerLinkDraft yes, FaultAnswerLinkDraft no) { return new FaultAnswerDraft("YES_NO", yes, no, List.of()); }
    private FaultAnswerDraft choices(FaultAnswerLinkDraft... choices) { return new FaultAnswerDraft("CHOICES", null, null, List.of(choices)); }
    private FaultAnswerLinkDraft link(String condition, String target, String type) { return new FaultAnswerLinkDraft(condition, target, type, List.of(), "READY", List.of(), List.of()); }
    private List<IsolationProcedureEndDraft> ends() { return List.of(new IsolationProcedureEndDraft("FEND-YES", "S1", 0, "结束", List.of(action("结束动作")), List.of()), new IsolationProcedureEndDraft("FEND-NO", "S1", 1, "结束", List.of(action("处理异常")), List.of())); }
}
