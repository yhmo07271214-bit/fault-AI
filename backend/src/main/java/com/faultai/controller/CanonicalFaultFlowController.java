package com.faultai.controller;

import com.faultai.dto.canonical.CanonicalBuildRequest;
import com.faultai.dto.canonical.CanonicalFaultFlow;
import com.faultai.service.canonical.CanonicalFaultFlowBuilder;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/canonical")
public class CanonicalFaultFlowController {
    private final CanonicalFaultFlowBuilder builder;

    public CanonicalFaultFlowController(CanonicalFaultFlowBuilder builder) {
        this.builder = builder;
    }

    @PostMapping("/build")
    public CanonicalFaultFlow build(@Valid @RequestBody CanonicalBuildRequest request) {
        return builder.build(request.draft(), request.document());
    }
}
