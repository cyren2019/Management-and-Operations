package com.company.ops.contract;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record MilestoneRow(
        long id,
        long contractId,
        int seqNo,
        String milestoneType,
        String milestoneName,
        LocalDate plannedDate,
        BigDecimal plannedAmount,
        boolean completed,
        LocalDate completedDate,
        String acceptanceResult,
        String remark,
        OffsetDateTime createdAt) {
}
