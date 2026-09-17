package com.faultai.dto.document;

/** Raw Word merge metadata retained when row/column spans cannot express every edge case. */
public record RawMergeInfo(Integer gridSpan, String verticalMerge, String horizontalMerge) {}
