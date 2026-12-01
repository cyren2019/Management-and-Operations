package com.company.ops.relation;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class RelationGraphIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void businessReadsProjectContractGraphWithScopeAndFilters() throws Exception {
        UserPrincipal business = createUser("graph_business", "BUSINESS");
        UserPrincipal outsider = createUser("graph_pm", "PROJECT_MANAGER");
        UserPrincipal rd = createUser("graph_rd", "RD");

        long p1 = insertProject("XM-T1", "SALES", business.userId());
        long p2 = insertProject("XM-T2", "RD", business.userId());
        insertProject("XM-T3", "SALES", business.userId());

        long customer = insertCustomer("KH-T1");
        long supplier = jdbc.queryForObject(
                "insert into counterparty(code, name, is_supplier) values ('GYS-T1','供应商T1',true) returning id",
                Long.class);
        long c1 = insertContract("HT-T1", business.userId(), "SALES", "IN",
                customer, null, new BigDecimal("1000.00"));
        long c2 = insertContract("HT-T2", business.userId(), "OUTSOURCE", "OUT",
                null, supplier, new BigDecimal("2000.00"));

        jdbc.update("insert into project_contract_relation(project_id, contract_id, relation_type, " +
                        "allocated_amount) values (?,?,?,?)",
                p1, c1, "REVENUE_SOURCE", new BigDecimal("1000.00"));
        jdbc.update("insert into project_contract_relation(project_id, contract_id, relation_type, " +
                        "allocated_ratio) values (?,?,?,?)",
                p2, c2, "OUTSOURCE_COST", new BigDecimal("0.500000"));

        MvcResult result = mockMvc.perform(get("/api/relations/graph").with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode body = json.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("nodes")).hasSize(4);
        assertThat(body.get("edges")).hasSize(2);
        assertThat(body.get("truncated").asBoolean()).isFalse();

        JsonNode ratioEdge = null;
        for (JsonNode edge : body.get("edges")) {
            if (edge.get("target").asText().equals("CONTRACT:" + c2)) {
                ratioEdge = edge;
            }
        }
        assertThat(ratioEdge).isNotNull();
        assertThat(ratioEdge.get("weight").decimalValue()).isEqualByComparingTo("1000.00");

        MvcResult isolated = mockMvc.perform(get("/api/relations/graph")
                        .param("includeIsolated", "true").with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json.readTree(isolated.getResponse().getContentAsString()).get("nodes")).hasSize(5);

        MvcResult byRelation = mockMvc.perform(get("/api/relations/graph")
                        .param("relationType", "REVENUE_SOURCE").with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json.readTree(byRelation.getResponse().getContentAsString()).get("edges")).hasSize(1);

        MvcResult focused = mockMvc.perform(get("/api/relations/graph")
                        .param("projectId", String.valueOf(p1)).with(user(business)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json.readTree(focused.getResponse().getContentAsString()).get("edges")).hasSize(1);

        MvcResult outOfScope = mockMvc.perform(get("/api/relations/graph").with(user(outsider)))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(json.readTree(outOfScope.getResponse().getContentAsString()).get("nodes")).isEmpty();

        mockMvc.perform(get("/api/relations/graph").with(user(rd)))
                .andExpect(status().isForbidden());
    }

    private long insertContract(String code, long ownerId, String type, String direction,
                                Long customerId, Long supplierId, BigDecimal amount) {
        return jdbc.queryForObject("""
                insert into contract(contract_code, contract_name, contract_type, contract_direction,
                    customer_id, supplier_id, original_amount, owner_id, created_by, updated_by)
                values (?,?,?,?,?,?,?,?,?,?)
                returning id
                """, Long.class, code, code, type, direction, customerId, supplierId, amount,
                ownerId, ownerId, ownerId);
    }
}
