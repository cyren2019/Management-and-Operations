package com.company.ops.project;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record ProgressRow(
        long id,
        String period,
        BigDecimal progressPercent,
        String remark,
        Long createdBy,
        OffsetDateTime createdAt) {
}
