package com.company.ops.contract;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record ContractRow(
        long id,
        String contractCode,
        String contractName,
        String contractType,
        String contractDirection,
        Long customerId,
        Long supplierId,
        LocalDate signDate,
        LocalDate startDate,
        LocalDate endDate,
        BigDecimal originalAmount,
        BigDecimal currentAmount,
        String taxStatus,
        String contractStatus,
        long ownerId,
        OffsetDateTime completedAt,
        OffsetDateTime terminatedAt,
        Long terminatedBy,
        String terminateReason,
        String remark,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long version,
        boolean unlinkedOutsource) {
}
