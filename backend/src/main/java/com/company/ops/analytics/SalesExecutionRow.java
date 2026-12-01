package com.company.ops.analytics;

import java.math.BigDecimal;

public record SalesExecutionRow(
        long contractId,
        String contractCode,
        String contractName,
        String contractStatus,
        long ownerId,
        String ownerName,
        BigDecimal currentAmount,
        BigDecimal totalCollected,
        BigDecimal totalOutsourcePaid,
        BigDecimal yearCollected,
        BigDecimal planCollectionRate) {
}
