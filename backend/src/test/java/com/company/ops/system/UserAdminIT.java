package com.company.ops.system;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class UserAdminIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void adminCreatesUserAndListsByKeyword() throws Exception {
        UserPrincipal admin = createUser("user_admin", "OPS_ADMIN");

        MvcResult created = mockMvc.perform(post("/api/users")
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "username", "new_pm",
                                "password", "InitialPass1",
                                "displayName", "新项目经理",
                                "phone", "13800000000",
                                "email", "pm@example.com",
                                "roleCodes", List.of("PROJECT_MANAGER")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("new_pm"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.roles[0]").value("PROJECT_MANAGER"))
                .andReturn();
        long userId = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/users").param("keyword", "new_pm").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        mockMvc.perform(get("/api/users/lookup").param("keyword", "新项目").with(user(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(userId));

        mockMvc.perform(post("/api/users")
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "username", "new_pm",
                                "password", "InitialPass1",
                                "displayName", "重复账号",
                                "roleCodes", List.of("BUSINESS")))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USERNAME_TAKEN"));

        Integer history = jdbc.queryForObject(
                "select count(*) from password_history where user_id = ?", Integer.class, userId);
        assertThat(history).isEqualTo(1);
    }

    @Test
    void nonAdminCannotManageUsers() throws Exception {
        UserPrincipal business = createUser("plain_business", "BUSINESS");
        mockMvc.perform(get("/api/users").with(user(business)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/roles").with(user(business)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCannotDisableOrDemoteSelf() throws Exception {
        UserPrincipal admin = createUser("self_admin", "OPS_ADMIN");

        mockMvc.perform(put("/api/users/" + admin.userId())
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "displayName", "管理员",
                                "status", "DISABLED",
                                "roleCodes", List.of("OPS_ADMIN")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANNOT_DISABLE_SELF"));

        mockMvc.perform(put("/api/users/" + admin.userId())
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "displayName", "管理员",
                                "status", "ACTIVE",
                                "roleCodes", List.of("BUSINESS")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANNOT_CHANGE_OWN_ROLES"));
    }

    @Test
    void resetPasswordReturnsTemporaryPasswordAndForcesChange() throws Exception {
        UserPrincipal admin = createUser("reset_admin", "OPS_ADMIN");
        UserPrincipal target = createUser("reset_target", "BUSINESS");

        MvcResult result = mockMvc.perform(post("/api/users/" + target.userId() + "/reset-password")
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true))
                .andExpect(jsonPath("$.temporaryPassword").isNotEmpty())
                .andReturn();
        String temporary = json.readTree(result.getResponse().getContentAsString())
                .get("temporaryPassword").asText();
        assertThat(temporary).hasSize(14);

        MockHttpSession session = login("reset_target", temporary);
        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true));

        Boolean mustChange = jdbc.queryForObject(
                "select must_change_password from app_user where id = ?", Boolean.class, target.userId());
        assertThat(mustChange).isTrue();
    }

    @Test
    void sessionsAreListedAndForceLogoutExpiresThem() throws Exception {
        UserPrincipal admin = createUser("session_admin", "OPS_ADMIN");
        MockHttpSession first = login("session_admin");
        MockHttpSession second = login("session_admin");

        mockMvc.perform(get("/api/users/" + admin.userId() + "/sessions").session(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(post("/api/users/" + admin.userId() + "/force-logout")
                        .session(first).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiredSessions").value(2));

        mockMvc.perform(get("/api/auth/me").session(first))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));

        mockMvc.perform(get("/api/auth/me").session(second))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rolePermissionsCanBeReplacedButOpsAdminIsImmutable() throws Exception {
        UserPrincipal admin = createUser("role_admin", "OPS_ADMIN");
        long businessRole = jdbc.queryForObject(
                "select id from role where code = 'BUSINESS'", Long.class);
        long opsAdminRole = jdbc.queryForObject(
                "select id from role where code = 'OPS_ADMIN'", Long.class);

        mockMvc.perform(put("/api/roles/" + businessRole + "/permissions")
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "codes", List.of("project.view", "contract.view")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.permissions.length()").value(2));

        mockMvc.perform(put("/api/roles/" + opsAdminRole + "/permissions")
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("codes", List.of("project.view")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROLE_IMMUTABLE"));

        mockMvc.perform(put("/api/roles/" + businessRole + "/permissions")
                        .with(user(admin)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("codes", List.of("no.such.permission")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNKNOWN_PERMISSION"));

        Long auditCount = jdbc.queryForObject(
                "select count(*) from audit_log where biz_type = 'ROLE' and action = 'UPDATE_PERMISSIONS'",
                Long.class);
        assertThat(auditCount).isNotNull().isGreaterThanOrEqualTo(1);
    }
}
