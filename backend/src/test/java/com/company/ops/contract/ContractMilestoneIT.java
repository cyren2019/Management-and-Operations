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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class ContractMilestoneIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void maintainsMilestonesForSalesContract() throws Exception {
        UserPrincipal business = createUser("ms_business", "BUSINESS");
        long customer = insertCustomer("KH-MS1");
        JsonNode contract = createContract(business, "SALES", "IN", customer, null, "节点测试", "100");
        long contractId = contract.get("id").asLong();
        long version = contract.get("version").asLong();

        MvcResult created = mockMvc.perform(post("/api/contracts/" + contractId + "/milestones")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "milestoneType", "COLLECTION",
                                "milestoneName", "首款",
                                "plannedDate", "2026-03-31",
                                "plannedAmount", new BigDecimal("40.00")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.seqNo").value(1))
                .andExpect(jsonPath("$.completed").value(false))
                .andReturn();
        long milestoneId = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/contracts/" + contractId + "/milestones").with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(post("/api/contracts/" + contractId + "/status")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE",
                                "version", version))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_REQUIRED"));

        mockMvc.perform(put("/api/contracts/" + contractId + "/milestones/" + milestoneId)
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "milestoneType", "COLLECTION",
                                "milestoneName", "首款（完成）",
                                "plannedDate", "2026-03-31",
                                "plannedAmount", new BigDecimal("40.00"),
                                "completed", true,
                                "completedDate", "2026-03-30"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completed").value(true));

        mockMvc.perform(delete("/api/contracts/" + contractId + "/milestones/" + milestoneId)
                        .with(user(business)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMPLETED_MILESTONE_IMMUTABLE"));

        // 类型不匹配：承揽合同不能录付款节点
        mockMvc.perform(post("/api/contracts/" + contractId + "/milestones")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "milestoneType", "PAYMENT",
                                "milestoneName", "错误节点",
                                "plannedDate", "2026-04-30",
                                "plannedAmount", new BigDecimal("1.00")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MILESTONE_TYPE_MISMATCH"));
    }

    @Test
    void generatesMonthlyMilestonesWithExactTotal() throws Exception {
        UserPrincipal business = createUser("ms_gen", "BUSINESS");
        long customer = insertCustomer("KH-MS2");
        JsonNode contract = createContract(business, "SALES", "IN", customer, null, "生成测试", "100");
        long contractId = contract.get("id").asLong();

        mockMvc.perform(post("/api/contracts/" + contractId + "/milestones/generate")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "milestoneType", "COLLECTION",
                                "fromMonth", "2026-01-01",
                                "toMonth", "2026-03-01",
                                "totalAmount", new BigDecimal("100.00")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].plannedAmount").value(33.33))
                .andExpect(jsonPath("$[1].plannedAmount").value(33.33))
                .andExpect(jsonPath("$[2].plannedAmount").value(33.34));

        BigDecimal total = jdbc.queryForObject(
                "select sum(planned_amount) from contract_milestone where contract_id = ?",
                BigDecimal.class, contractId);
        assertThat(total).isEqualByComparingTo("100.00");

        mockMvc.perform(post("/api/contracts/" + contractId + "/milestones/generate")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "milestoneType", "COLLECTION",
                                "fromMonth", "2026-02-01",
                                "toMonth", "2026-02-01",
                                "totalAmount", new BigDecimal("10.00")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MILESTONE_RANGE_EXISTS"));
    }

    @Test
    void outsourceContractCanBeActiveWithoutProject() throws Exception {
        UserPrincipal business = createUser("ms_outsource", "BUSINESS");
        long customer = insertCustomer("KH-MS3");
        long supplier = insertSupplier("GYS-MS3");
        JsonNode sales = createContract(business, "SALES", "IN", customer, null, "承揽来源", "1000");

        MvcResult created = mockMvc.perform(post("/api/contracts")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contractName":"无项目外委","contractType":"OUTSOURCE","contractDirection":"OUT",
                                 "supplierId":%d,"originalAmount":100,"ownerId":%d,
                                 "relations":[{"relatedContractId":%d,"allocatedAmount":100}]}
                                """.formatted(supplier, business.userId(), sales.get("id").asLong())))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode outsource = json.readTree(created.getResponse().getContentAsString());
        long id = outsource.get("id").asLong();

        mockMvc.perform(post("/api/contracts/" + id + "/status")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE",
                                "version", outsource.get("version").asLong()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contractStatus").value("ACTIVE"));

        mockMvc.perform(post("/api/contracts/" + id + "/milestones")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "milestoneType", "PAYMENT",
                                "milestoneName", "外委付款",
                                "plannedDate", "2026-03-31",
                                "plannedAmount", new BigDecimal("30.00")))))
                .andExpect(status().isCreated());
    }

    @Test
    void purchaseContractStillRequiresProject() throws Exception {
        UserPrincipal business = createUser("ms_purchase", "BUSINESS");
        long supplier = insertSupplier("GYS-MS4");
        JsonNode purchase = createContract(business, "PURCHASE", "OUT", null, supplier, "采购无项目", "100");

        mockMvc.perform(post("/api/contracts/" + purchase.get("id").asLong() + "/status")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "targetStatus", "ACTIVE",
                                "version", purchase.get("version").asLong()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_REQUIRED"));
    }

    private JsonNode createContract(UserPrincipal owner, String type, String direction,
                                    Long customerId, Long supplierId, String name,
                                    String amount) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("contractName", name);
        body.put("contractType", type);
        body.put("contractDirection", direction);
        if (customerId != null) {
            body.put("customerId", customerId);
        }
        if (supplierId != null) {
            body.put("supplierId", supplierId);
        }
        body.put("originalAmount", new BigDecimal(amount));
        body.put("ownerId", owner.userId());
        MvcResult result = mockMvc.perform(post("/api/contracts")
                        .with(user(owner)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private long insertSupplier(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_supplier) values (?,?,true) returning id",
                Long.class, code, code);
    }
}
