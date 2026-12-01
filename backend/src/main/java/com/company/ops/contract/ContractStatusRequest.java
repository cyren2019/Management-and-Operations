package com.company.ops.contract;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ContractStatusRequest(
        @NotBlank String targetStatus,
        String reason,
        @NotNull Long version) {
}
