package com.company.ops.fund;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

public record CashRecordRow(
        long id,
        String cashCode,
        String direction,
        String cashType,
        Long projectId,
        String projectName,
        Long contractId,
        String contractCode,
        String contractName,
        Long counterpartyId,
        String counterpartyName,
        Long milestoneId,
        BigDecimal amount,
        LocalDate transactionDate,
        String paymentMethod,
        String status,
        OffsetDateTime voidedAt,
        String voidReason,
        Long reversalOfId,
        boolean opening,
        String description,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long version) {
}
