package com.company.ops.checks;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/** Runs the daily data-quality views and returns one count per check. */
@Service
public class DailyCheckService {

    private static final Map<String, String> CHECKS = new LinkedHashMap<>();

    static {
        CHECKS.put("contract_allocation", "v_contract_allocation_check");
        CHECKS.put("cost_allocation", "v_cost_allocation_check");
        CHECKS.put("budget_items", "v_budget_item_check");
        CHECKS.put("depreciation_allocation", "v_depreciation_check");
        CHECKS.put("asset_usage_ratio", "v_asset_usage_check");
        CHECKS.put("cash_missing_project", "v_cash_missing_project_check");
        CHECKS.put("cost_project_relation", "v_cost_relation_check");
        CHECKS.put("revenue_project_relation", "v_revenue_relation_check");
        CHECKS.put("cash_milestone_contract", "v_milestone_contract_check");
        CHECKS.put("depreciation_asset_usage", "v_asset_usage_allocation_check");
        CHECKS.put("capitalized_cost", "v_capitalized_cost_check");
        CHECKS.put("capitalized_duplicate_expense", "v_capitalized_duplicate_expense_check");
        CHECKS.put("outsource_relation_missing", "v_outsource_relation_missing_check");
        CHECKS.put("outsource_relation_project", "v_outsource_relation_project_check");
        CHECKS.put("contract_relation_allocation", "v_contract_relation_allocation_check");
    }

    private final JdbcTemplate jdbc;

    public DailyCheckService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<String, Long> run() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : CHECKS.entrySet()) {
            Long count = jdbc.queryForObject("select count(*) from " + entry.getValue(), Long.class);
            result.put(entry.getKey(), count == null ? 0L : count);
        }
        return result;
    }

    public Map<String, String> checks() {
        return Map.copyOf(CHECKS);
    }
}
