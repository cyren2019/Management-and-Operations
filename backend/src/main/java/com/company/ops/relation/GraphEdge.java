package com.company.ops.relation;

import java.math.BigDecimal;

/**
 * 项目-合同关联边。weight 为分配金额；未填金额时按分配比例 × 合同有效金额折算。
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
        BigDecimal weight) {
}
