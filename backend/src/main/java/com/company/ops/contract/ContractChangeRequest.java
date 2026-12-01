package com.company.ops.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ContractChangeRequest(
        @NotBlank String changeType,
        @NotNull BigDecimal changeAmount,
        @NotNull LocalDate changeDate,
        LocalDate effectiveDate,
        BigDecimal beforeAmount,
        BigDecimal afterAmount,
        String description) {
}
