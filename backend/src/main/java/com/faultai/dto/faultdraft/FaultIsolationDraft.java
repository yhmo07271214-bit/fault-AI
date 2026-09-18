package com.faultai.dto.faultdraft;

import com.faultai.dto.semantic.DocumentSummary;
import java.util.List;

/** Fault XSD-aligned editable draft. This is deliberately not Fault XML. */
public record FaultIsolationDraft(
        DocumentSummary documentSummary,
        String entryStepId,
        List<IsolationStepDraft> isolationSteps,
        List<IsolationProcedureEndDraft> procedureEnds,
        List<FaultUnmappedItem> unmappedItems,
        List<FaultDraftReviewIssue> reviewIssues,
        List<FaultDraftSourceMapEntry> sourceMap,
        String status,
        String fingerprint
) {}
