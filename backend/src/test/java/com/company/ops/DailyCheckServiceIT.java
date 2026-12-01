package com.company.ops;

import com.company.ops.checks.DailyCheckService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class DailyCheckServiceIT extends IntegrationTestBase {

    @Autowired
    private DailyCheckService service;

    @Test
    void runsAllViewsAndFindsRelationViolation() {
        String suffix = String.valueOf(System.nanoTime());
        long user = jdbc.queryForObject(
                "insert into app_user(username, password_hash, display_name) values (?,?,?) returning id",
                Long.class, "dc_u_" + suffix, "x", "dc");
        long customer = jdbc.queryForObject(
                "insert into counterparty(code, name, is_customer) values (?,?,true) returning id",
                Long.class, "dc_c_" + suffix, "客户");
        long project = jdbc.queryForObject(
                "insert into project(project_code, project_name, project_type, manager_id, department_id) " +
                "values (?,?,'SALES',?,1) returning id",
                Long.class, "dc_p_" + suffix, "项目", user);
        long contract = jdbc.queryForObject(
                "insert into contract(contract_code, contract_name, contract_type, contract_direction, " +
                "customer_id, original_amount, owner_id) values (?,?,'SALES','IN',?,100.00,?) returning id",
                Long.class, "dc_ht_" + suffix, "合同", customer, user);

        // 没有 project_contract_relation，日检视图应命中
        jdbc.update("insert into cost_record(cost_code, project_id, contract_id, cost_category, cost_date, amount) " +
                "values (?,?,?, 'OTHER', '2026-11-01', 100.00)",
                "dc_cost_" + suffix, project, contract);

        Map<String, Long> result = service.run();

        assertThat(service.checks()).hasSize(15);
        assertThat(result).containsKeys(
                "contract_allocation", "cost_allocation", "budget_items", "depreciation_allocation",
                "asset_usage_ratio", "cash_missing_project", "cost_project_relation",
                "revenue_project_relation", "cash_milestone_contract", "depreciation_asset_usage",
                "capitalized_cost", "capitalized_duplicate_expense",
                "outsource_relation_missing", "outsource_relation_project",
                "contract_relation_allocation");
        assertThat(result.get("cost_project_relation")).isGreaterThanOrEqualTo(1);
    }
}
