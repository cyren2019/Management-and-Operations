package com.company.ops.analytics;

import java.math.BigDecimal;

public record ExecutionSummary(
        BigDecimal planIncome,
        BigDecimal actualIncome,
        BigDecimal planOutsourceExpense,
        BigDecimal actualOutsourceExpense) {
}
