package com.faultai.service.faultxml;

import com.faultai.dto.faultdraft.FaultActionDraft;
import com.faultai.dto.faultdraft.FaultAnswerLinkDraft;
import com.faultai.dto.faultdraft.FaultIsolationDraft;
import com.faultai.dto.faultdraft.IsolationProcedureEndDraft;
import com.faultai.dto.faultdraft.IsolationStepDraft;
import java.io.StringWriter;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

/** Compiles only the deterministic isolationMainProcedure XML fragment. */
@Component
public class FaultXmlCompiler {
    public String compile(FaultIsolationDraft draft) {
        try {
            Document document = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
            Element root = document.createElement("isolationMainProcedure");
            document.appendChild(root);
            for (IsolationStepDraft step : draft.isolationSteps()) appendStep(document, root, step);
            for (IsolationProcedureEndDraft end : draft.procedureEnds()) appendEnd(document, root, end);
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            StringWriter output = new StringWriter();
            transformer.transform(new DOMSource(document), new StreamResult(output));
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + output;
        } catch (Exception exception) {
            throw new FaultXmlCompileException("最终 Fault XML 编译失败。", exception);
        }
    }
    private void appendStep(Document document, Element root, IsolationStepDraft step) {
        Element element = document.createElement("isolationStep"); element.setAttribute("id", step.id()); root.appendChild(element);
        for (FaultActionDraft action : step.actions()) appendText(document, element, "action", action.text());
        appendText(document, element, "isolationStepQuestion", step.question().text());
        Element answer = document.createElement("isolationStepAnswer"); element.appendChild(answer);
        if ("YES_NO".equals(step.answer().type())) {
            Element yesNo = document.createElement("yesNoAnswer"); answer.appendChild(yesNo);
            appendReference(document, yesNo, "yesAnswer", step.answer().yesAnswer());
            appendReference(document, yesNo, "noAnswer", step.answer().noAnswer());
        } else {
            Element choices = document.createElement("listOfChoices"); answer.appendChild(choices);
            for (FaultAnswerLinkDraft choice : step.answer().choices()) {
                Element elementChoice = document.createElement("choice"); elementChoice.setAttribute("nextActionRefId", choice.targetRefId()); elementChoice.appendChild(document.createTextNode(choice.sourceCondition())); choices.appendChild(elementChoice);
            }
        }
    }
    private void appendEnd(Document document, Element root, IsolationProcedureEndDraft end) {
        Element element = document.createElement("isolationProcedureEnd"); element.setAttribute("id", end.id()); root.appendChild(element);
        for (FaultActionDraft action : end.actions()) appendText(document, element, "action", action.text());
    }
    private void appendReference(Document document, Element parent, String name, FaultAnswerLinkDraft link) { Element element = document.createElement(name); element.setAttribute("nextActionRefId", link.targetRefId()); parent.appendChild(element); }
    private void appendText(Document document, Element parent, String name, String text) { Element element = document.createElement(name); element.appendChild(document.createTextNode(text)); parent.appendChild(element); }
}
