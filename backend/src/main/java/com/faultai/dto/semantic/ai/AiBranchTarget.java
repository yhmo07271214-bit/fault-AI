package com.faultai.dto.semantic.ai;

import java.util.List;

public record AiBranchTarget(String type, Integer stepNo, String text, List<Integer> candidateStepNos) {}
