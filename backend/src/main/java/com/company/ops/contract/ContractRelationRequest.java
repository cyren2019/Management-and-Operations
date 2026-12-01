package com.company.ops.contract;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record ContractRelationRequest(
        @NotNull Long relatedContractId,
        BigDecimal allocatedAmount,
        BigDecimal allocatedRatio,
        @Size(max = 500) String description) {
}
