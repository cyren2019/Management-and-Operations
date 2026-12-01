package com.company.ops.contract;

import java.math.BigDecimal;

public record ContractProjectRow(
        long id,
        long projectId,
        String projectCode,
        String projectName,
        String relationType,
        BigDecimal allocatedAmount,
        BigDecimal allocatedRatio,
        String allocationMethod,
        String description) {
}
