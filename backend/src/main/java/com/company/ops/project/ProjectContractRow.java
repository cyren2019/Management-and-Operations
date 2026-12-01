package com.company.ops.project;

import java.math.BigDecimal;

public record ProjectContractRow(
        long contractId,
        String contractCode,
        String contractName,
        String contractType,
        String contractDirection,
        String contractStatus,
        BigDecimal currentAmount,
        String relationType,
        BigDecimal allocatedAmount,
        BigDecimal allocatedRatio,
        String allocationMethod,
        String description) {
}
