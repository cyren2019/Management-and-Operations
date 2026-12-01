package com.company.ops.contract;

import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record UpdateContractRelationRequest(
        BigDecimal allocatedAmount,
        BigDecimal allocatedRatio,
        @Size(max = 500) String description) {
}
