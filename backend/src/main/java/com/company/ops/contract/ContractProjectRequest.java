package com.company.ops.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record ContractProjectRequest(
        @NotNull Long projectId,
        @NotBlank String relationType,
        BigDecimal allocatedAmount,
        BigDecimal allocatedRatio,
        String allocationMethod,
        String description) {
}
