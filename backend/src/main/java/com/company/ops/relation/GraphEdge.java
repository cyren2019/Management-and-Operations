package com.company.ops.relation;

import java.math.BigDecimal;

/**
 * 合同之间的外委来源边。source 为外委合同，target 为承揽合同；
 * weight 为外委分配金额，未填金额时按分配比例 × 外委合同有效金额折算。
 */
public record GraphEdge(
        String id,
        long relationId,
        String source,
        String target,
        String relationType,
        BigDecimal allocatedAmount,
        BigDecimal allocatedRatio,
        BigDecimal contractAmount,
        BigDecimal weight,
        String description) {
}
