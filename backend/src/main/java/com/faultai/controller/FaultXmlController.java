package com.faultai.controller;

import com.faultai.dto.faultxml.FaultXmlCompileRequest;
import com.faultai.dto.faultxml.FaultXmlCompileResponse;
import com.faultai.service.faultxml.FaultXmlCompiler;
import com.faultai.service.faultxml.FaultXmlDraftValidator;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/fault/xml")
public class FaultXmlController {
    private static final Logger log = LoggerFactory.getLogger(FaultXmlController.class);
    private final FaultXmlDraftValidator validator;
    private final FaultXmlCompiler compiler;
    public FaultXmlController(FaultXmlDraftValidator validator, FaultXmlCompiler compiler) { this.validator = validator; this.compiler = compiler; }
    @PostMapping
    public FaultXmlCompileResponse compile(@RequestBody FaultXmlCompileRequest request) {
        var draft = request == null ? null : request.draft();
        log.info("FAULT_XML_COMPILE_START draftStatus={} stepCount={} endCount={}", draft == null ? null : draft.status(), draft == null || draft.isolationSteps() == null ? 0 : draft.isolationSteps().size(), draft == null || draft.procedureEnds() == null ? 0 : draft.procedureEnds().size());
        List<String> issues = validator.validate(draft);
        if (!issues.isEmpty()) { log.info("FAULT_XML_COMPILE_STATUS=BLOCKED issues={}", issues); return new FaultXmlCompileResponse("BLOCKED", FaultXmlCompileResponse.SCOPE, null, issues); }
        String xml = compiler.compile(draft);
        log.info("FAULT_XML_COMPILE_STATUS=GENERATED");
        return new FaultXmlCompileResponse("GENERATED", FaultXmlCompileResponse.SCOPE, xml, List.of());
    }
}
