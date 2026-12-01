package com.company.ops.contract;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record ContractChangeRow(
        long id,
        int changeNo,
        String changeType,
        BigDecimal changeAmount,
        LocalDate changeDate,
        LocalDate effectiveDate,
        String status,
        BigDecimal beforeAmount,
        BigDecimal afterAmount,
        String description,
        Long submittedBy,
        OffsetDateTime submittedAt,
        Long approvedBy,
        OffsetDateTime approvedAt,
        Long rejectedBy,
        OffsetDateTime rejectedAt,
        String rejectReason,
        long version) {
}
