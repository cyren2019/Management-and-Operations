package com.company.ops.fund;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record ReverseCashRequest(
        @NotBlank @Size(max = 500) String reason,
        LocalDate transactionDate) {
}
