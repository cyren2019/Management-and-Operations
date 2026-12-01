package com.company.ops.relation;

import java.math.BigDecimal;

/**
 * 图谱节点。kind 固定为 CONTRACT；id 是前端稳定的节点标识。
 */
public record GraphNode(
        String id,
        String kind,
        long bizId,
        String code,
        String name,
        String subType,
        String status,
        String direction,
        BigDecimal amount) {
}
