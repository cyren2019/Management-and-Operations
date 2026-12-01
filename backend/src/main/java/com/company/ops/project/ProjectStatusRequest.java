package com.company.ops.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ProjectStatusRequest(
        @NotBlank String targetStatus,
        String reason,
        @NotNull Long version) {
}
