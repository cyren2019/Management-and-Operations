package com.company.ops;

import com.company.ops.identity.UserPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.LinkedHashSet;
import java.util.Set;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    protected static final String PASSWORD = "Passw0rd!123";

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    protected UserPrincipal createUser(String username, String... roleCodes) {
        return createUser(username, false, roleCodes);
    }

    protected UserPrincipal createUser(String username, boolean mustChangePassword, String... roleCodes) {
        String hash = passwordEncoder.encode(PASSWORD);
        long userId = jdbc.queryForObject(
                "insert into app_user(username, password_hash, display_name, must_change_password) " +
                "values (?,?,?,?) returning id",
                Long.class, username, hash, username, mustChangePassword);
        for (String roleCode : roleCodes) {
            Long roleId = jdbc.queryForObject("select id from role where code = ?", Long.class, roleCode);
            jdbc.update("insert into user_role(user_id, role_id) values (?,?)", userId, roleId);
        }
        Set<String> roles = new LinkedHashSet<>(jdbc.queryForList(
                "select r.code from role r join user_role ur on ur.role_id = r.id where ur.user_id = ?",
                String.class, userId));
        Set<String> permissions = new LinkedHashSet<>(jdbc.queryForList(
                "select distinct p.code from permission p " +
                "join role_permission rp on rp.permission_id = p.id " +
                "join user_role ur on ur.role_id = rp.role_id where ur.user_id = ?",
                String.class, userId));
        return new UserPrincipal(userId, username, username, hash, mustChangePassword,
                true, true, roles, permissions);
    }

    protected long insertProject(String code, String type, long managerId) {
        return jdbc.queryForObject(
                "insert into project(project_code, project_name, project_type, manager_id, department_id) " +
                "values (?,?,?,?,1) returning id",
                Long.class, code, code, type, managerId);
    }

    protected long insertCustomer(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_customer) values (?,?,true) returning id",
                Long.class, code, code);
    }
}
