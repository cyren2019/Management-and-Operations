package com.company.ops.analytics;

import java.math.BigDecimal;

public record LinkedOutsourceRow(
        long contractId,
        String contractCode,
        String contractName,
        String contractStatus,
        BigDecimal currentAmount,
        BigDecimal allocatedAmount,
        BigDecimal share,
        BigDecimal planExpense,
        BigDecimal actualExpense,
        int paymentMilestoneCount) {
}
