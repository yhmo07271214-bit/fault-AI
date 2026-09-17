package com.faultai.dto.document;

import java.util.List;

public record TableRow(int rowIndex, List<TableCell> cells) {}
