package com.company.ops;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WriteGuardIT extends IntegrationTestBase {

    @Test
    void archivedProjectRejectsNewBusinessButAllowsReversalAndContractCash() {
        String suffix = String.valueOf(System.nanoTime());
        long user = user("wg_u_" + suffix);
        long customer = customer("wg_c_" + suffix);
        long active = project("wg_p_active_" + suffix, "SALES", user, null);
        long archived = project("wg_p_arch_" + suffix, "SALES", user, user);

        assertThatThrownBy(() -> cost("wg_cost1_" + suffix, archived, null, 100.00))
                .hasMessageContaining("archived project");
        assertThatThrownBy(() -> budget(archived, 1))
                .hasMessageContaining("archived project");
        assertThatThrownBy(() -> member(archived, user))
                .hasMessageContaining("archived project");

        // 红冲负数不受归档守卫影响
        assertThatCode(() -> costReversal("wg_cost2_" + suffix, archived))
                .doesNotThrowAnyException();

        // 已终止合同：普通业务拒绝，合同收付款放行
        long terminated = contract("wg_ht_terminated_" + suffix, user, customer, "TERMINATED");
        assertThatThrownBy(() -> revenue("wg_rev1_" + suffix, active, terminated))
                .hasMessageContaining("terminated contract");
        assertThatThrownBy(() -> settlement("wg_js1_" + suffix, terminated))
                .hasMessageContaining("terminated contract");
        assertThatThrownBy(() -> change("wg_ch1_" + suffix, terminated, user))
                .hasMessageContaining("terminated contract");
        assertThatCode(() -> cash("wg_cash1_" + suffix, active, terminated, "CONTRACT"))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> cash("wg_cash2_" + suffix, active, terminated, "OPERATING"))
                .hasMessageContaining("terminated contract");
    }

    @Test
    void depreciationAllocationToArchivedProjectIsRejected() {
        String suffix = String.valueOf(System.nanoTime());
        long user = user("wg_u2_" + suffix);
        long archived = project("wg_p_arch2_" + suffix, "SALES", user, user);
        long asset = jdbc.queryForObject(
                "insert into asset(asset_code, asset_name, original_value, capitalized_value) " +
                "values (?,?,100.00,100.00) returning id",
                Long.class, "wg_a_" + suffix, "资产");
        long depreciation = jdbc.queryForObject(
                "insert into depreciation_record(asset_id, period, amount) values (?, '2026-11', 100.00) returning id",
                Long.class, asset);

        assertThatThrownBy(() -> jdbc.update(
                "insert into depreciation_allocation(depreciation_record_id, project_id, ratio, amount) " +
                "values (?,?,1.0,100.00)", depreciation, archived))
                .hasMessageContaining("archived project");
    }

    private long user(String name) {
        return jdbc.queryForObject(
                "insert into app_user(username, password_hash, display_name) values (?,?,?) returning id",
                Long.class, name, "x", name);
    }

    private long customer(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_customer) values (?,?,true) returning id",
                Long.class, code, code);
    }

    private long project(String code, String type, long manager, Long archivedBy) {
        if (archivedBy == null) {
            return jdbc.queryForObject(
                    "insert into project(project_code, project_name, project_type, manager_id, department_id) " +
                    "values (?,?,?,?,1) returning id",
                    Long.class, code, code, type, manager);
        }
        return jdbc.queryForObject(
                "insert into project(project_code, project_name, project_type, manager_id, department_id, " +
                "project_status, archived_at, archived_by, archive_reason) " +
                "values (?,?,?,?,1,'ARCHIVED',now(),?,'test') returning id",
                Long.class, code, code, type, manager, archivedBy);
    }

    private long contract(String code, long owner, long customer, String status) {
        if ("TERMINATED".equals(status)) {
            return jdbc.queryForObject(
                    "insert into contract(contract_code, contract_name, contract_type, contract_direction, " +
                    "customer_id, original_amount, owner_id, contract_status, terminated_at, terminated_by, " +
                    "terminate_reason) values (?,?,'SALES','IN',?,100.00,?,'TERMINATED',now(),?,'test') returning id",
                    Long.class, code, code, customer, owner, owner);
        }
        return jdbc.queryForObject(
                "insert into contract(contract_code, contract_name, contract_type, contract_direction, " +
                "customer_id, original_amount, owner_id) values (?,?,'SALES','IN',?,100.00,?) returning id",
                Long.class, code, code, customer, owner);
    }

    private void cost(String code, long project, Long contract, double amount) {
        jdbc.update("insert into cost_record(cost_code, project_id, contract_id, cost_category, cost_date, amount) " +
                "values (?,?,cast(? as bigint), 'OTHER', '2026-11-01', ?)", code, project, contract, amount);
    }

    private void costReversal(String code, long project) {
        jdbc.update("insert into cost_record(cost_code, project_id, cost_category, cost_date, amount, void_reason) " +
                "values (?,?, 'OTHER', '2026-11-02', -10.00, 'red')", code, project);
    }

    private void budget(long project, int version) {
        jdbc.update("insert into budget_version(project_id, version_no, version_type, total_amount) " +
                "values (?,?, 'INITIAL', 0)", project, version);
    }

    private void member(long project, long user) {
        jdbc.update("insert into project_member(project_id, user_id, member_role) values (?,?,'MEMBER')",
                project, user);
    }

    private void revenue(String code, long project, long contract) {
        jdbc.update("insert into revenue_record(revenue_code, project_id, contract_id, revenue_date, amount, " +
                "recognition_basis) values (?,?,?, '2026-11-01', 100.00, 'MILESTONE')",
                code, project, contract);
    }

    private void settlement(String code, long contract) {
        jdbc.update("insert into contract_settlement(settlement_code, contract_id, settlement_date, amount) " +
                "values (?,?, '2026-11-01', 100.00)", code, contract);
    }

    private void change(String code, long contract, long user) {
        jdbc.update("insert into contract_change(contract_id, change_no, change_type, change_amount, change_date, " +
                "description, created_by) values (?,1,'TERMS',0,'2026-11-01',?,?)",
                contract, code, user);
    }

    private void cash(String code, long project, long contract, String type) {
        jdbc.update("insert into cash_record(cash_code, direction, cash_type, project_id, contract_id, amount, " +
                "transaction_date) values (?, 'IN', ?,?,?,100.00,'2026-11-01')",
                code, type, project, contract);
    }
}
