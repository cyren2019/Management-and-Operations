package com.company.ops.fund;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class CashRecordIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void financeRecordsUpdatesAndVoidsContractCash() throws Exception {
        UserPrincipal ops = createUser("cash_ops", "OPS_ADMIN");
        UserPrincipal finance = createUser("cash_finance", "FINANCE");
        UserPrincipal business = createUser("cash_business", "BUSINESS");
        long project = insertProject("CASH-P1", "SALES", ops.userId());
        long customer = insertCustomer("KH-CASH1");
        long contractId = activeSalesContract(ops, customer, project, "现金测试", "100");

        MvcResult created = mockMvc.perform(post("/api/cash-records")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("30.00"),
                                "transactionDate", "2026-03-20"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.direction").value("IN"))
                .andExpect(jsonPath("$.projectId").value(project))
                .andExpect(jsonPath("$.customerName").doesNotExist())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn();
        JsonNode cash = json.readTree(created.getResponse().getContentAsString());
        long id = cash.get("id").asLong();
        assertThat(cash.get("cashCode").asText()).startsWith("ZJ");
        assertThat(cash.get("counterpartyId").asLong()).isEqualTo(customer);

        mockMvc.perform(post("/api/cash-records")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("1.00"),
                                "transactionDate", "2026-03-20"))))
                .andExpect(status().isForbidden());

        MvcResult updated = mockMvc.perform(put("/api/cash-records/" + id)
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectId", project,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("35.00"),
                                "transactionDate", "2026-03-21",
                                "description", "调整",
                                "version", cash.get("version").asLong()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(35.00))
                .andReturn();
        long version = json.readTree(updated.getResponse().getContentAsString()).get("version").asLong();

        mockMvc.perform(get("/api/cash-records")
                        .param("contractId", String.valueOf(contractId))
                        .with(user(finance)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].amount").value(35.00));

        mockMvc.perform(post("/api/cash-records/" + id + "/void")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "reason", "录错", "version", version))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOID"));

        mockMvc.perform(put("/api/cash-records/" + id)
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectId", project,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("40.00"),
                                "transactionDate", "2026-03-21",
                                "version", version + 1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CASH_NOT_ACTIVE"));
    }

    @Test
    void reversalIsSingleAndBlocksOriginalVoid() throws Exception {
        UserPrincipal ops = createUser("cash_rev_ops", "OPS_ADMIN");
        UserPrincipal finance = createUser("cash_rev_fin", "FINANCE");
        long project = insertProject("CASH-P2", "SALES", ops.userId());
        long customer = insertCustomer("KH-CASH2");
        long contractId = activeSalesContract(ops, customer, project, "红冲测试", "100");

        MvcResult created = mockMvc.perform(post("/api/cash-records")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("50.00"),
                                "transactionDate", "2026-04-10"))))
                .andExpect(status().isCreated())
                .andReturn();
        long id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        MvcResult reversed = mockMvc.perform(post("/api/cash-records/" + id + "/reverse")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "reason", "退款", "transactionDate", "2026-04-12"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(-50.00))
                .andExpect(jsonPath("$.reversalOfId").value(id))
                .andReturn();
        long reversalId = json.readTree(reversed.getResponse().getContentAsString()).get("id").asLong();
        long reversalVersion = json.readTree(reversed.getResponse().getContentAsString())
                .get("version").asLong();

        mockMvc.perform(post("/api/cash-records/" + id + "/reverse")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("reason", "再冲"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ALREADY_REVERSED"));

        Long originalVersion = jdbc.queryForObject(
                "select version from cash_record where id = ?", Long.class, id);
        mockMvc.perform(post("/api/cash-records/" + id + "/void")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "reason", "作废原记录", "version", originalVersion))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REVERSED_IMMUTABLE"));

        mockMvc.perform(post("/api/cash-records/" + reversalId + "/void")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "reason", "撤销红冲", "version", reversalVersion))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOID"));

        mockMvc.perform(post("/api/cash-records/" + id + "/void")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "reason", "作废原记录", "version", originalVersion))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VOID"));
    }

    @Test
    void multiProjectContractRequiresLinkedProject() throws Exception {
        UserPrincipal ops = createUser("cash_multi_ops", "OPS_ADMIN");
        UserPrincipal finance = createUser("cash_multi_fin", "FINANCE");
        long p1 = insertProject("CASH-P3", "SALES", ops.userId());
        long p2 = insertProject("CASH-P4", "SALES", ops.userId());
        long other = insertProject("CASH-P5", "SALES", ops.userId());
        long customer = insertCustomer("KH-CASH3");
        JsonNode contract = createContract(ops, customer, "多项目合同", "100");
        long contractId = contract.get("id").asLong();
        linkProject(ops, contractId, p1, "50");
        linkProject(ops, contractId, p2, "50");
        activate(ops, contractId, contract.get("version").asLong());

        mockMvc.perform(post("/api/cash-records")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("10.00"),
                                "transactionDate", "2026-05-01"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_REQUIRED"));

        mockMvc.perform(post("/api/cash-records")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "projectId", other,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("10.00"),
                                "transactionDate", "2026-05-01"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_NOT_LINKED"));

        mockMvc.perform(post("/api/cash-records")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "projectId", p1,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("10.00"),
                                "transactionDate", "2026-05-01"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectId").value(p1));
    }

    private long activeSalesContract(UserPrincipal owner, long customer, long project,
                                     String name, String amount) throws Exception {
        JsonNode contract = createContract(owner, customer, name, amount);
        long id = contract.get("id").asLong();
        linkProject(owner, id, project, amount);
        activate(owner, id, contract.get("version").asLong());
        return id;
    }

    private JsonNode createContract(UserPrincipal owner, long customer, String name,
                                    String amount) throws Exception {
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

    private void linkProject(UserPrincipal owner, long contractId, long project, String amount)
            throws Exception {
        mockMvc.perform(post("/api/contracts/" + contractId + "/projects")
                        .with(user(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "projectId", project,
                                "relationType", "REVENUE_SOURCE",
                                "allocatedAmount", new BigDecimal(amount)))))
                .andExpect(status().isNoContent());
    }

    private void activate(UserPrincipal owner, long contractId, long version) throws Exception {
        mockMvc.perform(post("/api/contracts/" + contractId + "/status")
                        .with(user(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE", "version", version))))
                .andExpect(status().isOk());
    }
}
