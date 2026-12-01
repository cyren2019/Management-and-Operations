package com.company.ops.relation;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
    void businessReadsOutsourceOfGraphWithScopeAndFilters() throws Exception {
        UserPrincipal business = createUser("graph_business", "BUSINESS");
        UserPrincipal outsider = createUser("graph_pm", "PROJECT_MANAGER");
        UserPrincipal rd = createUser("graph_rd", "RD");

        long customer = insertCustomer("KH-T1");
        long supplier = insertSupplier("GYS-T1");
        long sales1 = insertContract("HT-C1", business.userId(), "SALES", "IN",
                customer, null, new BigDecimal("1000.00"));
        long outsource1 = insertContract("HT-W1", business.userId(), "OUTSOURCE", "OUT",
                null, supplier, new BigDecimal("1000.00"));
        long sales2 = insertContract("HT-C2", business.userId(), "SALES", "IN",
                customer, null, new BigDecimal("500.00"));
        long outsource2 = insertContract("HT-W2", business.userId(), "OUTSOURCE", "OUT",
                null, supplier, new BigDecimal("200.00"));
        insertContract("HT-C3", business.userId(), "SALES", "IN",
                customer, null, new BigDecimal("100.00"));

        insertRelation(outsource1, sales1, "400.00", null);
        insertRelation(outsource1, sales2, null, "0.500000");
        insertRelation(outsource2, sales1, "100.00", null);

        JsonNode body = graph(business);
        assertThat(body.get("nodes")).hasSize(4);
        assertThat(body.get("edges")).hasSize(3);
        assertThat(body.get("truncated").asBoolean()).isFalse();

        JsonNode ratioEdge = findEdge(body, outsource1, sales2);
        assertThat(ratioEdge).isNotNull();
        assertThat(ratioEdge.get("relationType").asText()).isEqualTo("OUTSOURCE_OF");
        assertThat(ratioEdge.get("weight").decimalValue()).isEqualByComparingTo("500.00");
        assertThat(ratioEdge.get("contractAmount").decimalValue()).isEqualByComparingTo("1000.00");

        assertThat(graph(business, "includeIsolated", "true").get("nodes")).hasSize(5);
        assertThat(graph(business, "contractStatus", "DRAFT").get("edges")).hasSize(3);
        assertThat(graph(business, "contractStatus", "ACTIVE").get("edges")).hasSize(0);
        assertThat(graph(business, "contractId", String.valueOf(sales1)).get("edges")).hasSize(2);
        assertThat(graph(business, "contractId", String.valueOf(outsource1)).get("edges")).hasSize(2);
        assertThat(graph(business, "keyword", "W1").get("edges")).hasSize(2);
        assertThat(graph(business, "ownerId", String.valueOf(business.userId())).get("edges")).hasSize(3);
        assertThat(graph(business, "ownerId", String.valueOf(outsider.userId())).get("edges")).hasSize(0);

        assertThat(graph(outsider).get("nodes")).isEmpty();
        mockMvc.perform(get("/api/relations/graph").with(user(rd)))
                .andExpect(status().isForbidden());
    }

    @Test
    void projectManagerSeesOnlyEdgesWhoseBothEndsAreVisible() throws Exception {
        UserPrincipal pm = createUser("graph_pm_visible", "PROJECT_MANAGER");
        UserPrincipal other = createUser("graph_other", "BUSINESS");
        long project = insertProject("XM-G1", "SALES", pm.userId());
        long customer = insertCustomer("KH-T2");
        long supplier = insertSupplier("GYS-T2");
        long sales = insertContract("HT-C10", other.userId(), "SALES", "IN",
                customer, null, new BigDecimal("1000.00"));
        long visibleOutsource = insertContract("HT-W10", other.userId(), "OUTSOURCE", "OUT",
                null, supplier, new BigDecimal("500.00"));
        long hiddenOutsource = insertContract("HT-W11", other.userId(), "OUTSOURCE", "OUT",
                null, supplier, new BigDecimal("300.00"));

        jdbc.update("insert into project_contract_relation(project_id, contract_id, relation_type, " +
                        "allocated_amount) values (?,?,?,?)",
                project, sales, "REVENUE_SOURCE", new BigDecimal("1000.00"));
        jdbc.update("insert into project_contract_relation(project_id, contract_id, relation_type, " +
                        "allocated_amount) values (?,?,?,?)",
                project, visibleOutsource, "OUTSOURCE_COST", new BigDecimal("500.00"));
        insertRelation(visibleOutsource, sales, "500.00", null);
        insertRelation(hiddenOutsource, sales, "300.00", null);

        JsonNode body = graph(pm);
        assertThat(body.get("nodes")).hasSize(2);
        assertThat(body.get("edges")).hasSize(1);
        assertThat(body.get("edges").get(0).get("source").asText())
                .isEqualTo("CONTRACT:" + visibleOutsource);
    }

    private JsonNode graph(UserPrincipal user, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/relations/graph").with(user(user));
        for (int i = 0; i + 1 < params.length; i += 2) {
            request = request.param(params[i], params[i + 1]);
        }
        MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode findEdge(JsonNode body, long outsourcingId, long contractingId) {
        String source = "CONTRACT:" + outsourcingId;
        String target = "CONTRACT:" + contractingId;
        for (JsonNode edge : body.get("edges")) {
            if (edge.get("source").asText().equals(source)
                    && edge.get("target").asText().equals(target)) {
                return edge;
            }
        }
        return null;
    }

    private long insertSupplier(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_supplier) values (?,?,true) returning id",
                Long.class, code, code);
    }

    private long insertRelation(long outsourcingId, long contractingId, String amount, String ratio) {
        return jdbc.queryForObject("""
                insert into contract_relation(contract_id, related_contract_id, relation_type,
                    allocated_amount, allocated_ratio)
                values (?,?, 'OUTSOURCE_OF', ?, ?)
                returning id
                """, Long.class, outsourcingId, contractingId,
                amount == null ? null : new BigDecimal(amount),
                ratio == null ? null : new BigDecimal(ratio));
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
