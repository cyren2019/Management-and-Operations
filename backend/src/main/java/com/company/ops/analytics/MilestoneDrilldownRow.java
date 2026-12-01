package com.company.ops.analytics;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MilestoneDrilldownRow(
        long id,
        long contractId,
        String contractCode,
        String contractName,
        String milestoneName,
        LocalDate plannedDate,
        BigDecimal plannedAmount,
        boolean completed,
        String contractStatus) {
}
