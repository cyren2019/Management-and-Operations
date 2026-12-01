package com.company.ops.scope;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ScopePolicyTest {

    private final ScopePolicy policy = new ScopePolicy();

    @Test
    void departmentHeadAndOpsAdminSeeAllModules() {
        for (String role : Set.of("DEPT_HEAD", "OPS_ADMIN")) {
            for (Module module : Module.values()) {
                assertThat(policy.resolve(Set.of(role), module))
                        .as(role + " / " + module)
                        .containsExactly(ScopeCode.ALL);
            }
        }
    }

    @Test
    void projectManagerMatrix() {
        assertThat(policy.resolve(Set.of("PROJECT_MANAGER"), Module.PROJECT))
                .containsExactly(ScopeCode.MEMBER_PROJECTS);
        assertThat(policy.resolve(Set.of("PROJECT_MANAGER"), Module.CONTRACT))
                .containsExactly(ScopeCode.OWNER_OR_PROJECT_CONTRACTS);
        assertThat(policy.resolve(Set.of("PROJECT_MANAGER"), Module.ASSET))
                .containsExactly(ScopeCode.USED_ASSETS);
        assertThat(policy.resolve(Set.of("PROJECT_MANAGER"), Module.REPORT))
                .containsExactly(ScopeCode.NONE);
    }

    @Test
    void businessMatrix() {
        assertThat(policy.resolve(Set.of("BUSINESS"), Module.PROJECT))
                .containsExactly(ScopeCode.ALL);
        assertThat(policy.resolve(Set.of("BUSINESS"), Module.CONTRACT))
                .containsExactly(ScopeCode.ALL);
        assertThat(policy.resolve(Set.of("BUSINESS"), Module.FUND))
                .containsExactly(ScopeCode.OWNER_OR_PROJECT_CONTRACTS);
        assertThat(policy.resolve(Set.of("BUSINESS"), Module.ASSET))
                .containsExactly(ScopeCode.SOURCED_ASSETS);
        assertThat(policy.resolve(Set.of("BUSINESS"), Module.RD))
                .containsExactly(ScopeCode.NONE);
    }

    @Test
    void financeAndRdMatrix() {
        assertThat(policy.resolve(Set.of("FINANCE"), Module.FUND))
                .containsExactly(ScopeCode.ALL);
        assertThat(policy.resolve(Set.of("FINANCE"), Module.SYSTEM))
                .containsExactly(ScopeCode.NONE);

        assertThat(policy.resolve(Set.of("RD"), Module.RD))
                .containsExactly(ScopeCode.ALL);
        assertThat(policy.resolve(Set.of("RD"), Module.COST))
                .containsExactly(ScopeCode.RD_COSTS);
        assertThat(policy.resolve(Set.of("RD"), Module.FUND))
                .containsExactly(ScopeCode.NONE);
        assertThat(policy.resolve(Set.of("RD"), Module.CONTRACT))
                .containsExactly(ScopeCode.PROJECT_CONTRACTS);
    }

    @Test
    void multipleRolesUnionAndAllWins() {
        assertThat(policy.resolve(Set.of("PROJECT_MANAGER", "FINANCE"), Module.PROJECT))
                .containsExactly(ScopeCode.ALL);
        assertThat(policy.resolve(Set.of("PROJECT_MANAGER", "RD"), Module.CONTRACT))
                .containsExactlyInAnyOrder(ScopeCode.OWNER_OR_PROJECT_CONTRACTS, ScopeCode.PROJECT_CONTRACTS);
    }

    @Test
    void unknownOrEmptyRoleIsNone() {
        assertThat(policy.resolve(Set.of(), Module.PROJECT)).containsExactly(ScopeCode.NONE);
        assertThat(policy.resolve(Set.of("UNKNOWN"), Module.PROJECT)).containsExactly(ScopeCode.NONE);
    }
}
