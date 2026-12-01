package com.company.ops.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record MemberRequest(
        @NotNull Long userId,
        @NotBlank String memberRole) {
}
