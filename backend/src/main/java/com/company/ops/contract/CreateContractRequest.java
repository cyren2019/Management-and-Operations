package com.company.ops.contract;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record CreateContractRequest(
        @NotBlank @Size(max = 200) String contractName,
        @NotBlank String contractType,
        @NotBlank String contractDirection,
        Long customerId,
        Long supplierId,
        LocalDate signDate,
        LocalDate startDate,
        LocalDate endDate,
        @NotNull @DecimalMin("0.00") BigDecimal originalAmount,
        String taxStatus,
        @NotNull Long ownerId,
        String remark,
        @Valid List<ContractRelationRequest> relations) {
}
