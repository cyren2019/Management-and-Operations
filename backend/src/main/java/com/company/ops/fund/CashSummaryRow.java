package com.company.ops.fund;

import java.math.BigDecimal;

public record CashSummaryRow(
        BigDecimal totalIn,
        BigDecimal totalOut) {
}
