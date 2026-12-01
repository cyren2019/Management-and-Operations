package com.company.ops.project;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class ProjectProgressIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void progressUpsertsPerPeriodAndKeepsHistory() throws Exception {
        UserPrincipal pm = createUser("progress_pm", "PROJECT_MANAGER");
        UserPrincipal otherPm = createUser("progress_other_pm", "PROJECT_MANAGER");
        UserPrincipal business = createUser("progress_business", "BUSINESS");
        long projectId = insertProject("PROGRESS_PROJECT", "SALES", pm.userId());

        MvcResult first = mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2026-11",
                                "progressPercent", 35.5,
                                "remark", "设计完成"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period").value("2026-11"))
                .andExpect(jsonPath("$.progressPercent").value(35.5))
                .andReturn();
        long progressId = json.readTree(first.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2026-11",
                                "progressPercent", 60.0,
                                "remark", "开发完成"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(progressId))
                .andExpect(jsonPath("$.progressPercent").value(60.0));

        mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2026-12",
                                "progressPercent", 80.0))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/projects/" + projectId + "/progress").with(user(pm)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].period").value("2026-12"))
                .andExpect(jsonPath("$[1].period").value("2026-11"));

        mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2026-12",
                                "progressPercent", 101))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2026-13",
                                "progressPercent", 10))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/projects/" + projectId + "/progress").with(user(otherPm)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(otherPm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2026-12",
                                "progressPercent", 50))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2026-12",
                                "progressPercent", 50))))
                .andExpect(status().isForbidden());

        Long audits = jdbc.queryForObject(
                "select count(*) from audit_log where biz_type = 'PROJECT_PROGRESS' and biz_id = ?",
                Long.class, progressId);
        assertThat(audits).isNotNull().isGreaterThanOrEqualTo(2);

        jdbc.update("""
                update project set project_status = 'ARCHIVED', archived_at = now(),
                    archived_by = ?, archive_reason = 'test' where id = ?
                """, pm.userId(), projectId);
        mockMvc.perform(post("/api/projects/" + projectId + "/progress")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "period", "2027-01",
                                "progressPercent", 90))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_ARCHIVED"));
    }

    @Test
    void latestProgressViewReflectsNewestPeriod() throws Exception {
        UserPrincipal pm = createUser("progress_view_pm", "PROJECT_MANAGER");
        long projectId = insertProject("PROGRESS_VIEW", "SALES", pm.userId());
        jdbc.update("insert into project_progress(project_id, period, progress_percent) values (?,?,?)",
                projectId, "2026-10", 20);
        jdbc.update("insert into project_progress(project_id, period, progress_percent) values (?,?,?)",
                projectId, "2026-11", 45);

        Map<String, Object> view = jdbc.queryForMap(
                "select period, progress_percent from v_project_latest_progress where project_id = ?",
                projectId);
        assertThat(view.get("period")).isEqualTo("2026-11");
        assertThat(((java.math.BigDecimal) view.get("progress_percent")).doubleValue())
                .isEqualTo(45.0);
    }
}
