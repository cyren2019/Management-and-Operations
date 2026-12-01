package com.company.ops.analytics;

import java.math.BigDecimal;

public record ExecutionMonthRow(
        String month,
        BigDecimal planIncome,
        BigDecimal actualIncome,
        BigDecimal planOutsourceExpense,
        BigDecimal actualOutsourceExpense) {
}
