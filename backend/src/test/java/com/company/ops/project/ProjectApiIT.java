package com.company.ops.project;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class ProjectApiIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void projectManagerCanCreateUpdateAndLinkOwnProject() throws Exception {
        UserPrincipal pm = createUser("pm_api", "PROJECT_MANAGER");
        UserPrincipal other = createUser("other_pm_api", "PROJECT_MANAGER");
        UserPrincipal member = createUser("project_member_api", "BUSINESS");

        MvcResult created = mockMvc.perform(post("/api/projects")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectName", "PM 项目",
                                "projectType", "SALES",
                                "managerId", pm.userId()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectStatus").value("PENDING"))
                .andReturn();
        JsonNode project = json.readTree(created.getResponse().getContentAsString());
        long projectId = project.get("id").asLong();
        long version = project.get("version").asLong();

        mockMvc.perform(get("/api/projects/" + projectId).with(user(pm)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/projects/" + projectId).with(user(other)))
                .andExpect(status().isNotFound());

        MvcResult updated = mockMvc.perform(put("/api/projects/" + projectId)
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectName", "PM 项目（更新）",
                                "projectType", "SALES",
                                "managerId", pm.userId(),
                                "version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectName").value("PM 项目（更新）"))
                .andReturn();
        version = json.readTree(updated.getResponse().getContentAsString()).get("version").asLong();

        mockMvc.perform(post("/api/projects/" + projectId + "/status")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE",
                                "version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectStatus").value("ACTIVE"));

        mockMvc.perform(post("/api/projects/" + projectId + "/members")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "userId", member.userId(),
                                "memberRole", "MEMBER"))))
                .andExpect(status().isNoContent());

        long second = insertProject("PM_API_SECOND", "SALES", pm.userId());
        mockMvc.perform(post("/api/projects/" + projectId + "/relations")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "relatedProjectId", second,
                                "relationType", "RELATED",
                                "description", "test"))))
                .andExpect(status().isNoContent());

        Long auditCount = jdbc.queryForObject(
                "select count(*) from audit_log where biz_type = 'PROJECT' and biz_id = ?", Long.class, projectId);
        assertThat(auditCount).isNotNull().isGreaterThanOrEqualTo(1);

        mockMvc.perform(get("/api/projects").param("keyword", "PM 项目").with(user(pm)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void businessUserCannotCreateProject() throws Exception {
        UserPrincipal business = createUser("biz_project_api", "BUSINESS");
        mockMvc.perform(post("/api/projects")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectName", "无权限项目",
                                "projectType", "SALES",
                                "managerId", business.userId()))))
                .andExpect(status().isForbidden());
    }
}
