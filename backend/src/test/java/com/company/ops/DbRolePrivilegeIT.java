package com.company.ops;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DbRolePrivilegeIT extends IntegrationTestBase {

    @Test
    void applicationRoleCannotMutateAuditOrDeleteLedgers() {
        assertThat(privilege("audit_log", "INSERT")).isTrue();
        assertThat(privilege("audit_log", "UPDATE")).isFalse();
        assertThat(privilege("audit_log", "DELETE")).isFalse();
        assertThat(privilege("audit_log", "TRUNCATE")).isFalse();

        assertThat(privilege("approval_record", "INSERT")).isTrue();
        assertThat(privilege("approval_record", "UPDATE")).isFalse();
        assertThat(privilege("approval_record", "TRUNCATE")).isFalse();

        assertThat(privilege("cost_record", "DELETE")).isFalse();
        assertThat(privilege("revenue_record", "DELETE")).isFalse();
        assertThat(privilege("cash_record", "DELETE")).isFalse();
        assertThat(privilege("contract_settlement", "DELETE")).isFalse();
        assertThat(privilege("depreciation_record", "DELETE")).isFalse();

        assertThat(privilege("project", "DELETE")).isFalse();
        assertThat(privilege("project", "UPDATE")).isTrue();
        assertThat(privilege("project", "TRUNCATE")).isFalse();
        assertThat(privilege("attachment", "DELETE")).isFalse();
    }

    private Boolean privilege(String table, String privilege) {
        return jdbc.queryForObject(
                "select has_table_privilege('ops_app', ?::text, ?::text)",
                Boolean.class, table, privilege);
    }
}
