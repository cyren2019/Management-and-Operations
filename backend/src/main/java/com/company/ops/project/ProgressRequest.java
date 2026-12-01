package com.company.ops.project;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ProgressRequest(
        @NotBlank @Pattern(regexp = "\\d{4}-(0[1-9]|1[0-2])", message = "period must be YYYY-MM")
        String period,
        @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal progressPercent,
        @Size(max = 500) String remark) {
}
