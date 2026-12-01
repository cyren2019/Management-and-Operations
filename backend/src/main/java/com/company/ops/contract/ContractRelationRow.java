package com.company.ops.contract;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 合同之间的外委来源关联。合同 ID 决定方向：外委合同是 source，承揽合同是 target。
 */
public record ContractRelationRow(
        long id,
        long outsourcingContractId,
        String outsourcingContractCode,
        String outsourcingContractName,
        long contractingContractId,
        String contractingContractCode,
        String contractingContractName,
        String relationType,
        BigDecimal allocatedAmount,
        BigDecimal allocatedRatio,
        BigDecimal outsourcingAmount,
        boolean hasCommonProject,
        String description,
        OffsetDateTime createdAt) {
}
