package com.company.ops.contract;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class ContractApiIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void businessCreatesContractLinksProjectAndHeadApprovesChange() throws Exception {
        UserPrincipal business = createUser("ct_business", "BUSINESS");
        UserPrincipal head = createUser("ct_head", "DEPT_HEAD");
        UserPrincipal pm = createUser("ct_pm", "PROJECT_MANAGER");
        UserPrincipal otherPm = createUser("ct_other_pm", "PROJECT_MANAGER");
        long project = insertProject("CT_P1", "SALES", pm.userId());
        long customer = insertCustomer("CT_C1");

        JsonNode contract = createContract(business, customer, "承揽合同", "100.00");
        long contractId = contract.get("id").asLong();
        long version = contract.get("version").asLong();

        mockMvc.perform(post("/api/contracts/" + contractId + "/projects")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectId", project,
                                "relationType", "REVENUE_SOURCE",
                                "allocatedAmount", new BigDecimal("100.00")))))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/projects/" + project + "/contracts").with(user(pm)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].contractId").value(contractId));
        mockMvc.perform(get("/api/projects/" + project + "/contracts").with(user(otherPm)))
                .andExpect(status().isNotFound());

        MvcResult activated = mockMvc.perform(post("/api/contracts/" + contractId + "/status")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE",
                                "version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contractStatus").value("ACTIVE"))
                .andReturn();
        version = json.readTree(activated.getResponse().getContentAsString()).get("version").asLong();

        JsonNode change = createChange(business, contractId);
        long changeId = change.get("id").asLong();

        mockMvc.perform(post("/api/contracts/" + contractId + "/changes/" + changeId + "/submit")
                        .with(user(business)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"));

        mockMvc.perform(post("/api/contracts/" + contractId + "/changes/" + changeId + "/approve")
                        .with(user(head)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(get("/api/contracts/" + contractId).with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentAmount").value(110.00));

        mockMvc.perform(get("/api/contracts/" + contractId).with(user(pm)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/contracts/" + contractId).with(user(otherPm)))
                .andExpect(status().isNotFound());

        Long approvals = jdbc.queryForObject(
                "select count(*) from approval_record where doc_type = 'CONTRACT_CHANGE' " +
                "and doc_id = ? and action = 'APPROVE'", Long.class, changeId);
        assertThat(approvals).isNotNull().isGreaterThanOrEqualTo(1);

        Long audits = jdbc.queryForObject(
                "select count(*) from audit_log where biz_type = 'CONTRACT' and biz_id = ?", Long.class, contractId);
        assertThat(audits).isNotNull().isGreaterThanOrEqualTo(1);
    }

    @Test
    void projectManagerCannotCreateContract() throws Exception {
        UserPrincipal pm = createUser("ct_pm2", "PROJECT_MANAGER");
        long customer = insertCustomer("CT_C2");
        mockMvc.perform(post("/api/contracts")
                        .with(user(pm)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractName", "无权限合同",
                                "contractType", "SALES",
                                "contractDirection", "IN",
                                "customerId", customer,
                                "originalAmount", new BigDecimal("100.00"),
                                "ownerId", pm.userId()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void submitterCannotApproveOwnChange() throws Exception {
        UserPrincipal ops = createUser("ct_ops", "OPS_ADMIN");
        UserPrincipal pm = createUser("ct_pm3", "PROJECT_MANAGER");
        long project = insertProject("CT_P3", "SALES", pm.userId());
        long customer = insertCustomer("CT_C3");

        JsonNode contract = createContract(ops, customer, "自审测试合同", "100.00");
        long contractId = contract.get("id").asLong();
        long version = contract.get("version").asLong();

        mockMvc.perform(post("/api/contracts/" + contractId + "/projects")
                        .with(user(ops)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectId", project,
                                "relationType", "REVENUE_SOURCE",
                                "allocatedAmount", new BigDecimal("100.00")))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/contracts/" + contractId + "/status")
                        .with(user(ops)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE",
                                "version", version))))
                .andExpect(status().isOk());

        JsonNode change = createChange(ops, contractId);
        long changeId = change.get("id").asLong();

        mockMvc.perform(post("/api/contracts/" + contractId + "/changes/" + changeId + "/submit")
                        .with(user(ops)).with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/contracts/" + contractId + "/changes/" + changeId + "/approve")
                        .with(user(ops)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SELF_APPROVAL"));
    }

    private JsonNode createContract(UserPrincipal owner, long customer, String name, String amount) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/contracts")
                        .with(user(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractName", name,
                                "contractType", "SALES",
                                "contractDirection", "IN",
                                "customerId", customer,
                                "originalAmount", new BigDecimal(amount),
                                "ownerId", owner.userId()))))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createChange(UserPrincipal user, long contractId) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/contracts/" + contractId + "/changes")
                        .with(user(user)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "changeType", "AMOUNT",
                                "changeAmount", new BigDecimal("10.00"),
                                "changeDate", "2026-11-01",
                                "beforeAmount", new BigDecimal("100.00"),
                                "afterAmount", new BigDecimal("110.00")))))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }
}
