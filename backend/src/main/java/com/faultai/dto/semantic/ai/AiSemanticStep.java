package com.faultai.dto.semantic.ai;

import java.util.List;

public record AiSemanticStep(Integer stepNo, AiSemanticText subject, AiSemanticText action,
                             AiSemanticDecision decision, List<AiSemanticBranch> branches,
                             List<String> reviewFlags) {}
