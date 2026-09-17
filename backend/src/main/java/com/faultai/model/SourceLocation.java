package com.faultai.model;

/** Source metadata is intentionally nullable: future evidence need not originate from one table cell. */
public record SourceLocation(Integer tableIndex, Integer rowIndex, Integer columnIndex, String columnName, String sourceText) {}
