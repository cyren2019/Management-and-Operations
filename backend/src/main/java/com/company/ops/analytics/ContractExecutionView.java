package com.company.ops.analytics;

import java.time.LocalDate;
import java.util.List;

public record ContractExecutionView(
        long contractId,
        String contractCode,
        String contractName,
        String contractStatus,
        LocalDate windowStart,
        LocalDate windowEnd,
        ExecutionSummary summary,
        List<ExecutionMonthRow> months,
        List<LinkedOutsourceRow> linkedOutsources,
        int hiddenOutsourceCount,
        int outsourcesWithoutPlan,
        boolean hasOpeningCash) {
}
