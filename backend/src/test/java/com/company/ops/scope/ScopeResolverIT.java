package com.company.ops.scope;

import com.company.ops.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Transactional
class ScopeResolverIT extends IntegrationTestBase {

    @Autowired
    private ScopeService scopeService;

    @Test
    void projectManagerSeesOwnAndMemberProjectsAndRelatedContracts() {
        long pm = user("pm");
        long other = user("other");
        long business = user("biz");
        role(pm, "PROJECT_MANAGER");
        role(business, "BUSINESS");

        long p1 = project("P1", "SALES", pm);
        long p2 = project("P2", "SALES", other);
        long p3 = project("P3", "SALES", other);
        member(p2, pm);

        long customer = customer("CUST1");
        long c1 = contract("C1", pm, customer);
        long c2 = contract("C2", business, customer);
        long c3 = contract("C3", pm, customer);
        relation(p1, c1);
        relation(p3, c2);

        ScopeContext projectScope = scopeService.context(pm, Module.PROJECT);
        assertThat(projectScope.projectIds()).containsExactlyInAnyOrder(p1, p2);
        assertThat(projectScope.projectIds()).doesNotContain(p3);

        ScopeContext contractScope = scopeService.context(pm, Module.CONTRACT);
        assertThat(contractScope.contractIds()).contains(c1, c3);
        assertThat(contractScope.contractIds()).doesNotContain(c2);

        scopeService.assertWritable(pm, Module.PROJECT, p1, null, null);
        scopeService.assertWritable(pm, Module.CONTRACT, null, c1, null);
        assertThatThrownBy(() -> scopeService.assertWritable(pm, Module.PROJECT, p3, null, null))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> scopeService.assertWritable(pm, Module.CONTRACT, null, c2, null))
                .isInstanceOf(ScopeAccessDeniedException.class);
    }

    @Test
    void financeGetsAllReadScope() {
        long finance = user("fin");
        role(finance, "FINANCE");
        long someone = user("someone");
        long p = project("P_FIN", "SALES", someone);

        ScopeContext scope = scopeService.context(finance, Module.PROJECT);
        assertThat(scope.allProjects()).isTrue();
        scopeService.assertWritable(finance, Module.PROJECT, p, null, null);
    }

    @Test
    void businessContractScopeIsAll() {
        long business = user("biz2");
        role(business, "BUSINESS");
        long someone = user("someone2");
        long customer = customer("CUST2");
        long c = contract("C_BIZ", someone, customer);

        ScopeContext scope = scopeService.context(business, Module.CONTRACT);
        assertThat(scope.allContracts()).isTrue();
        scopeService.assertWritable(business, Module.CONTRACT, null, c, null);
    }

    @Test
    void rdRelatedProjectsIncludeAppliedDeliverables() {
        long rd = user("rd");
        role(rd, "RD");
        long sales = user("sales");
        long rdProject = project("P_RD", "RD", rd);
        long salesProject = project("P_SALES", "SALES", sales);
        long customer = customer("CUST3");
        long c = contract("C_RD", sales, customer);
        relation(salesProject, c);

        long deliverable = jdbc.queryForObject(
                "insert into rd_deliverable(deliverable_code, deliverable_name, project_id) " +
                "values (?,?,?) returning id",
                Long.class, "D1", "成果1", rdProject);
        jdbc.update("insert into rd_deliverable_application(deliverable_id, project_id) values (?,?)",
                deliverable, salesProject);

        ScopeContext projectScope = scopeService.context(rd, Module.PROJECT);
        assertThat(projectScope.projectIds()).contains(rdProject, salesProject);

        ScopeContext costScope = scopeService.context(rd, Module.COST);
        assertThat(costScope.projectIds()).contains(rdProject);
    }

    @Test
    void userWithoutRoleGetsEmptyScope() {
        long nobody = user("nobody");
        long someone = user("someone3");
        long p = project("P_NONE", "SALES", someone);

        ScopeContext scope = scopeService.context(nobody, Module.PROJECT);
        assertThat(scope.codes()).containsExactly(ScopeCode.NONE);
        assertThat(scope.projectIds()).isEmpty();
        assertThatThrownBy(() -> scopeService.assertWritable(nobody, Module.PROJECT, p, null, null))
                .isInstanceOf(ScopeAccessDeniedException.class);
    }

    private long user(String name) {
        return jdbc.queryForObject(
                "insert into app_user(username, password_hash, display_name) values (?,?,?) returning id",
                Long.class, name, "x", name);
    }

    private void role(long userId, String roleCode) {
        Long roleId = jdbc.queryForObject("select id from role where code = ?", Long.class, roleCode);
        jdbc.update("insert into user_role(user_id, role_id) values (?,?)", userId, roleId);
    }

    private long project(String code, String type, long manager) {
        return jdbc.queryForObject(
                "insert into project(project_code, project_name, project_type, manager_id, department_id) " +
                "values (?,?,?,?,1) returning id",
                Long.class, code, code, type, manager);
    }

    private void member(long projectId, long userId) {
        jdbc.update("insert into project_member(project_id, user_id, member_role) values (?,?,'MEMBER')",
                projectId, userId);
    }

    private long customer(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_customer) values (?,?,true) returning id",
                Long.class, code, code);
    }

    private long contract(String code, long owner, long customer) {
        return jdbc.queryForObject(
                "insert into contract(contract_code, contract_name, contract_type, contract_direction, " +
                "customer_id, original_amount, owner_id) values (?,?,'SALES','IN',?,100.00,?) returning id",
                Long.class, code, code, customer, owner);
    }

    private void relation(long projectId, long contractId) {
        jdbc.update("insert into project_contract_relation(project_id, contract_id, relation_type, allocated_ratio) " +
                "values (?,?,'REVENUE_SOURCE',1.0)", projectId, contractId);
    }
}
