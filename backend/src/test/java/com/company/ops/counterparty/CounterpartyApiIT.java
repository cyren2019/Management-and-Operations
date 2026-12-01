package com.company.ops.counterparty;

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
class CounterpartyApiIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void businessManagesCounterpartyAndReadsDictionaries() throws Exception {
        UserPrincipal business = createUser("cp_business", "BUSINESS");
        UserPrincipal pm = createUser("cp_pm", "PROJECT_MANAGER");

        MvcResult created = mockMvc.perform(post("/api/counterparties")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", "客户甲",
                                "customer", true,
                                "supplier", false))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        JsonNode row = json.readTree(created.getResponse().getContentAsString());
        long id = row.get("id").asLong();
        long version = row.get("version").asLong();
        String code = row.get("code").asText();
        assertThat(code).matches("WL\\d{4}\\d{4}");

        mockMvc.perform(get("/api/counterparties").param("role", "customer").with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1));

        MvcResult updated = mockMvc.perform(put("/api/counterparties/" + id)
                        .param("version", String.valueOf(version))
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "code", "MANUAL001",
                                "name", "客户甲（更新）",
                                "customer", true,
                                "supplier", false))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("客户甲（更新）"))
                .andExpect(jsonPath("$.code").value(code))
                .andReturn();
        version = json.readTree(updated.getResponse().getContentAsString()).get("version").asLong();

        mockMvc.perform(post("/api/counterparties/" + id + "/status")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "status", "DISABLED",
                                "version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISABLED"));

        mockMvc.perform(post("/api/counterparties")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", "无权限客户",
                                "customer", true,
                                "supplier", false))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/dictionaries").param("types", "COST_CATEGORY").with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("COST_CATEGORY"));

        MvcResult rules = mockMvc.perform(get("/api/number-rules").with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode cpRule = null;
        for (JsonNode item : json.readTree(rules.getResponse().getContentAsString())) {
            if ("COUNTERPARTY".equals(item.get("bizType").asText())) {
                cpRule = item;
            }
        }
        assertThat(cpRule).isNotNull();
        assertThat(cpRule.get("prefix").asText()).isEqualTo("WL");
        assertThat(cpRule.get("seqWidth").asInt()).isEqualTo(4);

        Long audits = jdbc.queryForObject(
                "select count(*) from audit_log where biz_type = 'COUNTERPARTY' and biz_id = ?", Long.class, id);
        assertThat(audits).isNotNull().isGreaterThanOrEqualTo(1);
    }
}
