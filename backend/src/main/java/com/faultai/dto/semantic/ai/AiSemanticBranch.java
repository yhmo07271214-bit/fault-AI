package com.faultai.dto.semantic.ai;

import java.util.List;

public record AiSemanticBranch(String condition, String answerRole, AiSemanticText transitionAction,
                               AiBranchTarget target, List<String> cellIds, List<String> reviewFlags) {}
