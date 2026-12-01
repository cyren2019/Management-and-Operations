package com.company.ops.analytics;

import java.math.BigDecimal;
import java.util.Map;

public record MonthlyFlowRow(
        String month,
        BigDecimal actualIn,
        BigDecimal actualOut,
        BigDecimal planIn,
        Map<String, BigDecimal> actualInByType,
        Map<String, BigDecimal> actualOutByType) {
}
