package com.company.ops.analytics;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsService service;

    public AnalyticsController(AnalyticsService service) {
        this.service = service;
    }

    @GetMapping("/dashboard/income-expense")
    @PreAuthorize("hasAuthority('dashboard.view')")
    public DashboardIncomeExpenseView incomeExpense(@RequestParam int year,
                                                    @RequestParam(required = false) Integer month) {
        return service.dashboard(year, month);
    }

    @GetMapping("/dashboard/sales-execution")
    @PreAuthorize("hasAuthority('dashboard.view') and hasAuthority('contract.view') "
            + "and hasAuthority('fund.view')")
    public List<SalesExecutionRow> salesExecution(@RequestParam int year) {
        return service.salesExecution(year);
    }

    @GetMapping("/dashboard/milestones")
    @PreAuthorize("hasAuthority('dashboard.view') and hasAuthority('contract.view')")
    public List<MilestoneDrilldownRow> milestones(@RequestParam(required = false) String from,
                                                  @RequestParam(required = false) String to) {
        return service.dashboardMilestones(from, to);
    }

    @GetMapping("/contracts/{id}/execution")
    @PreAuthorize("hasAuthority('contract.view')")
    public ContractExecutionView execution(@PathVariable long id) {
        return service.execution(id);
    }
}
