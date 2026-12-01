package com.company.ops.fund;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record VoidCashRequest(
        @NotBlank @Size(max = 500) String reason,
        @NotNull Long version) {
}
