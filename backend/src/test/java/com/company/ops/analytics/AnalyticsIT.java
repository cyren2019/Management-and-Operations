package com.company.ops.analytics;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class AnalyticsIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void dashboardAndContractExecutionUseCashAndOutsourceScope() throws Exception {
        UserPrincipal business = createUser("ana_business", "BUSINESS");
        long customer = insertCustomer("KH-ANA1");
        long supplier = supplier("GYS-ANA1");
        long p1 = project("ANA-P1", business.userId());
        long p2 = project("ANA-P2", business.userId());
        YearMonth now = YearMonth.now();
        YearMonth next = now.plusMonths(1);

        long s1 = contract("ANA-S1", "SALES", "IN", customer, null, business.userId(), "1000", now);
        long s2 = contract("ANA-S2", "SALES", "IN", customer, null, business.userId(), "500", now);
        long outsource = contract("ANA-O1", "OUTSOURCE", "OUT", null, supplier, business.userId(), "100", now);
        linkProject(s1, p1, "1000");
        linkProject(s2, p2, "500");
        activate(s1);
        activate(s2);
        activate(outsource);
        relation(outsource, s1, "60");
        relation(outsource, s2, "40");

        milestone(s1, "COLLECTION", "承揽回款", now.atDay(15), "50");
        milestone(s1, "COLLECTION", "下月回款", next.atDay(10), "25");
        milestone(outsource, "PAYMENT", "外委付款", now.atDay(15), "10");
        cash("ANA-C1", "IN", s1, p1, customer, now.atDay(5), "30", false);
        cash("ANA-C2", "OUT", outsource, null, supplier, now.atDay(6), "20", false);
        cash("ANA-C3", "IN", s1, p1, customer, LocalDate.of(2025, 12, 31), "999", true);

        MvcResult dashboardResult = mockMvc.perform(get("/api/analytics/dashboard/income-expense")
                        .param("year", String.valueOf(now.getYear()))
                        .param("month", String.valueOf(now.getMonthValue()))
                        .with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode dashboard = json.readTree(dashboardResult.getResponse().getContentAsString());
        assertThat(dashboard.get("allScope").asBoolean()).isFalse();
        assertThat(dashboard.get("yearActualIn").decimalValue()).isEqualByComparingTo("30");
        assertThat(dashboard.get("yearActualOut").decimalValue()).isEqualByComparingTo("20");
        assertThat(dashboard.get("monthActualIn").decimalValue()).isEqualByComparingTo("30");
        assertThat(dashboard.get("monthActualOut").decimalValue()).isEqualByComparingTo("20");
        assertThat(dashboard.get("selectedMonthPlanIn").decimalValue()).isEqualByComparingTo("50");
        assertThat(dashboard.get("nextMonthPlanIn").decimalValue()).isEqualByComparingTo("25");
        JsonNode currentMonth = dashboard.get("months").get(now.getMonthValue() - 1);
        assertThat(currentMonth.get("month").asText()).isEqualTo(now.toString());
        assertThat(currentMonth.get("planIn").decimalValue()).isEqualByComparingTo("50");
        assertThat(currentMonth.get("actualInByType").get("CONTRACT").decimalValue())
                .isEqualByComparingTo("30");
        assertThat(currentMonth.get("actualOutByType").get("CONTRACT").decimalValue())
                .isEqualByComparingTo("20");

        MvcResult executionResult = mockMvc.perform(
                        get("/api/analytics/contracts/" + s1 + "/execution").with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode execution = json.readTree(executionResult.getResponse().getContentAsString());
        assertThat(execution.get("summary").get("planIncome").decimalValue())
                .isEqualByComparingTo("75");
        assertThat(execution.get("summary").get("actualIncome").decimalValue())
                .isEqualByComparingTo("30");
        assertThat(execution.get("summary").get("planOutsourceExpense").decimalValue())
                .isEqualByComparingTo("6");
        assertThat(execution.get("summary").get("actualOutsourceExpense").decimalValue())
                .isEqualByComparingTo("12");
        assertThat(execution.get("hasOpeningCash").asBoolean()).isTrue();
        assertThat(execution.get("hiddenOutsourceCount").asInt()).isZero();
        assertThat(execution.get("outsourcesWithoutPlan").asInt()).isZero();
        JsonNode linked = execution.get("linkedOutsources");
        assertThat(linked).hasSize(1);
        assertThat(linked.get(0).get("share").decimalValue()).isEqualByComparingTo("0.6");
        assertThat(linked.get(0).get("planExpense").decimalValue()).isEqualByComparingTo("6");
        assertThat(linked.get(0).get("actualExpense").decimalValue()).isEqualByComparingTo("12");
        JsonNode monthRow = findMonth(execution.get("months"), now.toString());
        assertThat(monthRow.get("planIncome").decimalValue()).isEqualByComparingTo("50");
        assertThat(monthRow.get("actualIncome").decimalValue()).isEqualByComparingTo("30");
        assertThat(monthRow.get("planOutsourceExpense").decimalValue()).isEqualByComparingTo("6");
        assertThat(monthRow.get("actualOutsourceExpense").decimalValue()).isEqualByComparingTo("12");

        JsonNode s2Execution = json.readTree(mockMvc.perform(
                        get("/api/analytics/contracts/" + s2 + "/execution").with(user(business)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(s2Execution.get("summary").get("planOutsourceExpense").decimalValue())
                .isEqualByComparingTo("4");
        assertThat(s2Execution.get("summary").get("actualOutsourceExpense").decimalValue())
                .isEqualByComparingTo("8");

        MvcResult listResult = mockMvc.perform(get("/api/analytics/dashboard/sales-execution")
                        .param("year", String.valueOf(now.getYear()))
                        .with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode rows = json.readTree(listResult.getResponse().getContentAsString());
        JsonNode s1Row = null;
        for (JsonNode row : rows) {
            if (row.get("contractId").asLong() == s1) {
                s1Row = row;
            }
        }
        assertThat(s1Row).isNotNull();
        assertThat(s1Row.get("totalCollected").decimalValue()).isEqualByComparingTo("30");
        assertThat(s1Row.get("totalOutsourcePaid").decimalValue()).isEqualByComparingTo("12");
        assertThat(s1Row.get("planCollectionRate").decimalValue()).isEqualByComparingTo("40");

        MvcResult milestoneResult = mockMvc.perform(get("/api/analytics/dashboard/milestones")
                        .param("from", now.toString())
                        .param("to", now.toString())
                        .with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json.readTree(milestoneResult.getResponse().getContentAsString())).hasSize(1);
    }

    @Test
    void outsourceIsHiddenWhenOutsideContractScope() throws Exception {
        UserPrincipal ops = createUser("ana2_ops", "OPS_ADMIN");
        UserPrincipal rd = createUser("ana2_rd", "RD");
        long customer = insertCustomer("KH-ANA2");
        long supplier = supplier("GYS-ANA2");
        long p1 = project("ANA-P3", rd.userId());
        YearMonth now = YearMonth.now();

        long sales = contract("ANA-S3", "SALES", "IN", customer, null, ops.userId(), "1000", now);
        long outsource = contract("ANA-O2", "OUTSOURCE", "OUT", null, supplier, ops.userId(), "100", now);
        linkProject(sales, p1, "1000");
        activate(sales);
        activate(outsource);
        relation(outsource, sales, "100");
        milestone(sales, "COLLECTION", "回款", now.atDay(15), "20");
        milestone(outsource, "PAYMENT", "付款", now.atDay(15), "10");
        cash("ANA-C4", "OUT", outsource, null, supplier, now.atDay(6), "10", false);

        JsonNode execution = json.readTree(mockMvc.perform(
                        get("/api/analytics/contracts/" + sales + "/execution").with(user(rd)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(execution.get("hiddenOutsourceCount").asInt()).isEqualTo(1);
        assertThat(execution.get("linkedOutsources")).isEmpty();
        assertThat(execution.get("summary").get("planOutsourceExpense").decimalValue())
                .isEqualByComparingTo("0");
        assertThat(execution.get("summary").get("actualOutsourceExpense").decimalValue())
                .isEqualByComparingTo("0");
        assertThat(execution.get("summary").get("planIncome").decimalValue())
                .isEqualByComparingTo("20");
    }

    private JsonNode findMonth(JsonNode months, String month) {
        for (JsonNode row : months) {
            if (month.equals(row.get("month").asText())) {
                return row;
            }
        }
        throw new AssertionError("month not found: " + month);
    }

    private long supplier(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_supplier) values (?,?,true) returning id",
                Long.class, code, code);
    }

    private long project(String code, long managerId) {
        return jdbc.queryForObject("""
                insert into project(project_code, project_name, project_type, manager_id, department_id)
                values (?,?,'SALES',?,1) returning id
                """, Long.class, code, code, managerId);
    }

    private long contract(String code, String type, String direction, Long customerId,
                          Long supplierId, long ownerId, String amount, YearMonth month) {
        return jdbc.queryForObject("""
                insert into contract(contract_code, contract_name, contract_type, contract_direction,
                    customer_id, supplier_id, sign_date, start_date, end_date, original_amount,
                    contract_status, owner_id)
                values (?,?,?,?,?,?,?,?,?,?,'DRAFT',?) returning id
                """, Long.class, code, code, type, direction, customerId, supplierId,
                month.atDay(1), month.atDay(1), month.plusMonths(6).atEndOfMonth(),
                new BigDecimal(amount), ownerId);
    }

    private void linkProject(long contractId, long projectId, String amount) {
        jdbc.update("""
                insert into project_contract_relation(project_id, contract_id, relation_type,
                    allocated_amount)
                values (?,?,'REVENUE_SOURCE',?)
                """, projectId, contractId, new BigDecimal(amount));
    }

    private void activate(long contractId) {
        jdbc.update("update contract set contract_status = 'ACTIVE' where id = ?", contractId);
    }

    private void relation(long outsourceId, long salesId, String amount) {
        jdbc.update("""
                insert into contract_relation(contract_id, related_contract_id, relation_type,
                    allocated_amount)
                values (?,?,'OUTSOURCE_OF',?)
                """, outsourceId, salesId, new BigDecimal(amount));
    }

    private void milestone(long contractId, String type, String name, LocalDate date, String amount) {
        Integer seq = jdbc.queryForObject(
                "select coalesce(max(seq_no), 0) + 1 from contract_milestone where contract_id = ?",
                Integer.class, contractId);
        jdbc.update("""
                insert into contract_milestone(contract_id, seq_no, milestone_type, milestone_name,
                    planned_date, planned_amount)
                values (?,?,?,?,?,?)
                """, contractId, seq, type, name, date, new BigDecimal(amount));
    }

    private void cash(String code, String direction, long contractId, Long projectId,
                      Long counterpartyId, LocalDate date, String amount, boolean opening) {
        jdbc.update("""
                insert into cash_record(cash_code, direction, cash_type, project_id, contract_id,
                    counterparty_id, amount, transaction_date, status, is_opening)
                values (?,?,'CONTRACT',?,?,?,?,?,'ACTIVE',?)
                """, code, direction, projectId, contractId, counterpartyId,
                new BigDecimal(amount), date, opening);
    }
}
