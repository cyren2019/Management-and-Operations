package com.company.ops.fund;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CashRecordUpdateRequest(
        Long projectId,
        Long milestoneId,
        @NotBlank @Size(max = 20) String cashType,
        @NotNull @DecimalMin("0.01") BigDecimal amount,
        @NotNull LocalDate transactionDate,
        @Size(max = 32) String paymentMethod,
        @Size(max = 2000) String description,
        @NotNull Long version) {
}
