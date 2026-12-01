package com.company.ops.fund;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class CashPaymentCapIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void outsourcePaymentsCannotExceedContractAmount() throws Exception {
        UserPrincipal ops = createUser("cap_ops", "OPS_ADMIN");
        UserPrincipal finance = createUser("cap_fin", "FINANCE");
        long customer = insertCustomer("KH-CAP1");
        long supplier = supplier("GYS-CAP1");
        long sales = salesContract(ops, customer);
        long contract = outsourceContract(ops, supplier, sales, "100");

        JsonNode first = pay(finance, contract, "60");
        JsonNode second = pay(finance, contract, "40");
        assertThat(payError(finance, contract, "1")).isEqualTo("PAYMENT_EXCEEDS_CONTRACT");

        mockMvc.perform(put("/api/cash-records/" + second.get("id").asLong())
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("50.00"),
                                "transactionDate", "2026-03-02",
                                "version", second.get("version").asLong()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_CONTRACT"));

        MvcResult twentyNine = mockMvc.perform(put("/api/cash-records/" + second.get("id").asLong())
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal("39.00"),
                                "transactionDate", "2026-03-02",
                                "version", second.get("version").asLong()))))
                .andExpect(status().isOk())
                .andReturn();
        long version = json.readTree(twentyNine.getResponse().getContentAsString())
                .get("version").asLong();

        mockMvc.perform(get("/api/cash-records/summary")
                        .param("contractId", String.valueOf(contract))
                        .with(user(finance)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalOut").value(99.00));

        // 红冲后净额下降，可以继续付款至上限
        mockMvc.perform(post("/api/cash-records/" + first.get("id").asLong() + "/reverse")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("reason", "退款"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount").value(-60.00));
        pay(finance, contract, "61");
        assertThat(payError(finance, contract, "1")).isEqualTo("PAYMENT_EXCEEDS_CONTRACT");

        // 作废后不再计入累计
        mockMvc.perform(post("/api/cash-records/" + second.get("id").asLong() + "/void")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("reason", "录错", "version", version))))
                .andExpect(status().isOk());
        pay(finance, contract, "39");
    }

    @Test
    void openingPaymentsCountTowardsCap() throws Exception {
        UserPrincipal ops = createUser("cap_open_ops", "OPS_ADMIN");
        UserPrincipal finance = createUser("cap_open_fin", "FINANCE");
        long customer = insertCustomer("KH-CAP2");
        long supplier = supplier("GYS-CAP2");
        long sales = salesContract(ops, customer);
        long contract = outsourceContract(ops, supplier, sales, "100");

        jdbc.update("""
                insert into cash_record(cash_code, direction, cash_type, contract_id, amount,
                    transaction_date, status, is_opening)
                values (?, 'OUT', 'CONTRACT', ?, 90.00, '2025-12-31', 'ACTIVE', true)
                """, "CAP-OPEN-" + System.nanoTime(), contract);

        assertThat(payError(finance, contract, "20")).isEqualTo("PAYMENT_EXCEEDS_CONTRACT");
        pay(finance, contract, "10");
    }

    @Test
    void contractChangeCannotReduceBelowPaid() throws Exception {
        UserPrincipal ops = createUser("cap_chg_ops", "OPS_ADMIN");
        UserPrincipal head = createUser("cap_chg_head", "DEPT_HEAD");
        UserPrincipal finance = createUser("cap_chg_fin", "FINANCE");
        long customer = insertCustomer("KH-CAP3");
        long supplier = supplier("GYS-CAP3");
        long sales = salesContract(ops, customer);
        long contract = outsourceContract(ops, supplier, sales, "100");

        pay(finance, contract, "100");

        JsonNode change = json.readTree(mockMvc.perform(post("/api/contracts/" + contract + "/changes")
                        .with(user(ops)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "changeType", "AMOUNT",
                                "changeAmount", new BigDecimal("-20.00"),
                                "changeDate", "2026-03-03",
                                "beforeAmount", new BigDecimal("100.00"),
                                "afterAmount", new BigDecimal("80.00")))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString());

        mockMvc.perform(post("/api/contracts/" + contract + "/changes/"
                        + change.get("id").asLong() + "/submit")
                        .with(user(ops)).with(csrf()))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/contracts/" + contract + "/changes/"
                        + change.get("id").asLong() + "/approve")
                        .with(user(head)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAYMENT_EXCEEDS_CONTRACT"));
    }

    @Test
    void databaseTriggerRejectsDirectOverpayment() throws Exception {
        UserPrincipal ops = createUser("cap_db_ops", "OPS_ADMIN");
        long customer = insertCustomer("KH-CAP4");
        long supplier = supplier("GYS-CAP4");
        long sales = salesContract(ops, customer);
        long contract = outsourceContract(ops, supplier, sales, "100");

        assertThatThrownBy(() -> jdbc.update("""
                insert into cash_record(cash_code, direction, cash_type, contract_id, amount,
                    transaction_date, status)
                values (?, 'OUT', 'CONTRACT', ?, 101.00, '2026-03-04', 'ACTIVE')
                """, "CAP-DIRECT-" + System.nanoTime(), contract))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private long salesContract(UserPrincipal owner, long customer) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/contracts")
                        .with(user(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractName", "承揽来源",
                                "contractType", "SALES",
                                "contractDirection", "IN",
                                "customerId", customer,
                                "originalAmount", new BigDecimal("1000.00"),
                                "ownerId", owner.userId()))))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private long outsourceContract(UserPrincipal owner, long supplier, long salesId, String amount)
            throws Exception {
        MvcResult created = mockMvc.perform(post("/api/contracts")
                        .with(user(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contractName":"外委付款上限","contractType":"OUTSOURCE",
                                 "contractDirection":"OUT","supplierId":%d,"originalAmount":%s,
                                 "ownerId":%d,
                                 "relations":[{"relatedContractId":%d,"allocatedAmount":%s}]}
                                """.formatted(supplier, amount, owner.userId(), salesId, amount)))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode contract = json.readTree(created.getResponse().getContentAsString());
        long id = contract.get("id").asLong();
        mockMvc.perform(post("/api/contracts/" + id + "/status")
                        .with(user(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE",
                                "version", contract.get("version").asLong()))))
                .andExpect(status().isOk());
        return id;
    }

    private JsonNode pay(UserPrincipal finance, long contractId, String amount) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/cash-records")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal(amount),
                                "transactionDate", "2026-03-01"))))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private String payError(UserPrincipal finance, long contractId, String amount) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/cash-records")
                        .with(user(finance)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "contractId", contractId,
                                "cashType", "CONTRACT",
                                "amount", new BigDecimal(amount),
                                "transactionDate", "2026-03-01"))))
                .andExpect(status().isBadRequest())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("code").asText();
    }

    private long supplier(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_supplier) values (?,?,true) returning id",
                Long.class, code, code);
    }
}
