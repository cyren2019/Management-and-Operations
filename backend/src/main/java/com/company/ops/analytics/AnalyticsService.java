package com.company.ops.analytics;

import com.company.ops.common.BusinessException;
import com.company.ops.common.NotFoundException;
import com.company.ops.contract.ContractRepository;
import com.company.ops.contract.ContractRow;
import com.company.ops.identity.CurrentUser;
import com.company.ops.scope.Module;
import com.company.ops.scope.ScopeContext;
import com.company.ops.scope.ScopeService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class AnalyticsService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final int MAX_EXECUTION_MONTHS = 240;

    private final AnalyticsRepository repository;
    private final ContractRepository contractRepository;
    private final ScopeService scopeService;

    public AnalyticsService(AnalyticsRepository repository,
                            ContractRepository contractRepository,
                            ScopeService scopeService) {
        this.repository = repository;
        this.contractRepository = contractRepository;
        this.scopeService = scopeService;
    }

    public DashboardIncomeExpenseView dashboard(int year, Integer month) {
        if (year < 2000 || year > 2100) {
            throw new BusinessException("INVALID_YEAR", "year must be between 2000 and 2100");
        }
        if (month != null && (month < 1 || month > 12)) {
            throw new BusinessException("INVALID_MONTH", "month must be between 1 and 12");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.FUND);
        List<MonthlyFlowRow> months = repository.monthlyFlows(scope, year);

        BigDecimal yearIn = sum(months, MonthlyFlowRow::actualIn);
        BigDecimal yearOut = sum(months, MonthlyFlowRow::actualOut);
        BigDecimal monthIn = null;
        BigDecimal monthOut = null;
        BigDecimal selectedPlan = null;
        if (month != null) {
            MonthlyFlowRow row = months.get(month - 1);
            monthIn = row.actualIn();
            monthOut = row.actualOut();
            selectedPlan = repository.planIn(scope, YearMonth.of(year, month), false);
        }

        YearMonth now = YearMonth.now();
        BigDecimal nextPlan = null;
        if (year == now.getYear() && (month == null || month == now.getMonthValue())) {
            nextPlan = repository.planIn(scope, now.plusMonths(1), true);
        }
        boolean allScope = scope.allContracts() && scope.allProjects();
        return new DashboardIncomeExpenseView(
                year,
                month,
                allScope,
                yearIn,
                yearOut,
                yearIn.subtract(yearOut),
                monthIn,
                monthOut,
                monthIn == null ? null : monthIn.subtract(monthOut),
                selectedPlan,
                nextPlan,
                months);
    }

    public List<SalesExecutionRow> salesExecution(int year) {
        if (year < 2000 || year > 2100) {
            throw new BusinessException("INVALID_YEAR", "year must be between 2000 and 2100");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.FUND);
        return repository.salesExecution(scope, year, 20);
    }

    public ContractExecutionView execution(long contractId) {
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.CONTRACT);
        ContractRow contract = contractRepository.find(contractId)
                .orElseThrow(() -> new NotFoundException("contract not found"));
        if (!scope.canWriteContract(contractId)) {
            throw new NotFoundException("contract not found");
        }
        if (!"SALES".equals(contract.contractType())) {
            throw new BusinessException("NOT_SALES_CONTRACT",
                    "contract execution is only available for sales contracts");
        }

        List<Long> allOutsource = repository.outsourceIds(contractId);
        List<Long> visible = allOutsource.stream().filter(scope::canWriteContract).toList();
        int hidden = allOutsource.size() - visible.size();

        List<ExecutionMonthRow> rows = repository.executionMonths(contractId, visible);
        List<LinkedOutsourceRow> linked = repository.linkedOutsources(contractId, visible);
        ExecutionSummary summary = summarize(rows);

        YearMonth first = startMonth(contract);
        YearMonth last = endMonth(contract);
        for (ExecutionMonthRow row : rows) {
            YearMonth ym = YearMonth.parse(row.month());
            if (first == null || ym.isBefore(first)) {
                first = ym;
            }
            if (last == null || ym.isAfter(last)) {
                last = ym;
            }
        }
        if (first == null) {
            first = YearMonth.now();
        }
        if (last == null || last.isBefore(first)) {
            last = first;
        }
        long span = ChronoUnit.MONTHS.between(first, last);
        if (span > MAX_EXECUTION_MONTHS - 1L) {
            first = last.minusMonths(MAX_EXECUTION_MONTHS - 1L);
        }

        List<ExecutionMonthRow> months = fill(rows, first, last);
        int withoutPlan = (int) linked.stream()
                .filter(row -> row.paymentMilestoneCount() == 0)
                .count();
        boolean opening = repository.hasOpeningCash(contractId, visible);
        return new ContractExecutionView(
                contract.id(),
                contract.contractCode(),
                contract.contractName(),
                contract.contractStatus(),
                first.atDay(1),
                last.atEndOfMonth(),
                summary,
                months,
                linked,
                hidden,
                withoutPlan,
                opening);
    }

    public List<MilestoneDrilldownRow> dashboardMilestones(String from, String to) {
        YearMonth fromMonth = from == null || from.isBlank()
                ? YearMonth.now() : YearMonth.parse(from);
        YearMonth toMonth = to == null || to.isBlank()
                ? fromMonth : YearMonth.parse(to);
        if (fromMonth.isAfter(toMonth)) {
            throw new BusinessException("INVALID_MILESTONE_RANGE",
                    "from month must not be after to month");
        }
        ScopeContext scope = scopeService.context(CurrentUser.id(), Module.FUND);
        return repository.dashboardMilestones(scope, fromMonth, toMonth);
    }

    private ExecutionSummary summarize(List<ExecutionMonthRow> rows) {
        BigDecimal planIncome = ZERO;
        BigDecimal actualIncome = ZERO;
        BigDecimal planExpense = ZERO;
        BigDecimal actualExpense = ZERO;
        for (ExecutionMonthRow row : rows) {
            planIncome = planIncome.add(row.planIncome());
            actualIncome = actualIncome.add(row.actualIncome());
            planExpense = planExpense.add(row.planOutsourceExpense());
            actualExpense = actualExpense.add(row.actualOutsourceExpense());
        }
        return new ExecutionSummary(planIncome, actualIncome, planExpense, actualExpense);
    }

    private List<ExecutionMonthRow> fill(List<ExecutionMonthRow> rows, YearMonth first, YearMonth last) {
        Map<YearMonth, ExecutionMonthRow> byMonth = new LinkedHashMap<>();
        for (ExecutionMonthRow row : rows) {
            byMonth.put(YearMonth.parse(row.month()), row);
        }
        List<ExecutionMonthRow> result = new ArrayList<>();
        for (YearMonth ym = first; !ym.isAfter(last); ym = ym.plusMonths(1)) {
            result.add(byMonth.getOrDefault(ym, new ExecutionMonthRow(
                    ym.toString(), ZERO, ZERO, ZERO, ZERO)));
        }
        return result;
    }

    private YearMonth startMonth(ContractRow contract) {
        LocalDate start = contract.startDate();
        if (start == null) {
            start = contract.signDate();
        }
        if (start == null && contract.createdAt() != null) {
            start = contract.createdAt().atZoneSameInstant(SHANGHAI).toLocalDate();
        }
        return start == null ? null : YearMonth.from(start);
    }

    private YearMonth endMonth(ContractRow contract) {
        LocalDate end = contract.endDate();
        if (contract.completedAt() != null) {
            LocalDate done = contract.completedAt().atZoneSameInstant(SHANGHAI).toLocalDate();
            if (end == null || done.isBefore(end)) {
                end = done;
            }
        }
        if (contract.terminatedAt() != null) {
            LocalDate terminated = contract.terminatedAt().atZoneSameInstant(SHANGHAI).toLocalDate();
            if (end == null || terminated.isBefore(end)) {
                end = terminated;
            }
        }
        return end == null ? null : YearMonth.from(end);
    }

    private <T> BigDecimal sum(List<T> rows, java.util.function.Function<T, BigDecimal> getter) {
        return rows.stream().map(getter).filter(java.util.Objects::nonNull)
                .reduce(ZERO, BigDecimal::add);
    }
}
