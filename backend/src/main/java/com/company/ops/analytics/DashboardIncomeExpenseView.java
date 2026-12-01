package com.company.ops.analytics;

import java.math.BigDecimal;
import java.util.List;

public record DashboardIncomeExpenseView(
        int year,
        Integer month,
        boolean allScope,
        BigDecimal yearActualIn,
        BigDecimal yearActualOut,
        BigDecimal yearNetCash,
        BigDecimal monthActualIn,
        BigDecimal monthActualOut,
        BigDecimal monthNetCash,
        BigDecimal selectedMonthPlanIn,
        BigDecimal nextMonthPlanIn,
        List<MonthlyFlowRow> months) {
}
