package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.Evidence;
import java.util.List;

public record FaultActionDraft(String text, List<Evidence> sourceRefs) {}
