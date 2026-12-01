package com.company.ops.contract;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;

public record MilestoneRequest(
        @NotBlank @Size(max = 20) String milestoneType,
        @NotBlank @Size(max = 200) String milestoneName,
        @NotNull LocalDate plannedDate,
        @NotNull @DecimalMin("0.00") BigDecimal plannedAmount,
        Boolean completed,
        LocalDate completedDate,
        @Size(max = 200) String acceptanceResult,
        @Size(max = 500) String remark) {
}
