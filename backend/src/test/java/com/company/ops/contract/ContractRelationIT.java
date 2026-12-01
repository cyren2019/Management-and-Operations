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
class ContractRelationIT extends IntegrationTestBase {

    @Autowired
    private ObjectMapper json;

    @Test
    void createsOutsourceContractWithRelationsAndMaintainsThem() throws Exception {
        UserPrincipal business = createUser("relation_business", "BUSINESS");
        long customer = insertCustomer("KH-R1");
        long supplier = insertSupplier("GYS-R1");

        long sales1 = createContract(business, """
                {"contractName":"承揽一","contractType":"SALES","contractDirection":"IN",
                 "customerId":%d,"originalAmount":1000,"ownerId":%d}
                """.formatted(customer, business.userId()));
        long sales2 = createContract(business, """
                {"contractName":"承揽二","contractType":"SALES","contractDirection":"IN",
                 "customerId":%d,"originalAmount":500,"ownerId":%d}
                """.formatted(customer, business.userId()));
        long sales3 = createContract(business, """
                {"contractName":"承揽三","contractType":"SALES","contractDirection":"IN",
                 "customerId":%d,"originalAmount":500,"ownerId":%d}
                """.formatted(customer, business.userId()));

        MvcResult created = mockMvc.perform(post("/api/contracts")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contractName":"外委一","contractType":"OUTSOURCE","contractDirection":"OUT",
                                 "supplierId":%d,"originalAmount":600,"ownerId":%d,
                                 "relations":[{"relatedContractId":%d,"allocatedAmount":400,
                                               "description":"主要外委"}]}
                                """.formatted(supplier, business.userId(), sales1)))
                .andExpect(status().isCreated())
                .andReturn();
        long outsource = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/contracts/{id}/relations", outsource).with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].contractingContractId").value(sales1))
                .andExpect(jsonPath("$[0].relationType").value("OUTSOURCE_OF"));

        mockMvc.perform(get("/api/relations/graph").with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.edges.length()").value(1))
                .andExpect(jsonPath("$.edges[0].source").value("CONTRACT:" + outsource))
                .andExpect(jsonPath("$.edges[0].target").value("CONTRACT:" + sales1))
                .andExpect(jsonPath("$.edges[0].weight").value(400));

        mockMvc.perform(get("/api/contracts/{id}", outsource).with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unlinkedOutsource").value(false));

        // 新建外委必须至少关联一份承揽合同
        mockMvc.perform(post("/api/contracts")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contractName":"无关联外委","contractType":"OUTSOURCE","contractDirection":"OUT",
                                 "supplierId":%d,"originalAmount":100,"ownerId":%d}
                                """.formatted(supplier, business.userId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RELATION_REQUIRED"));

        // 分配合计不得超过外委金额
        mockMvc.perform(post("/api/contracts")
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"contractName":"超额外委","contractType":"OUTSOURCE","contractDirection":"OUT",
                                 "supplierId":%d,"originalAmount":100,"ownerId":%d,
                                 "relations":[{"relatedContractId":%d,"allocatedAmount":101}]}
                                """.formatted(supplier, business.userId(), sales1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RELATION_ALLOCATION_EXCEEDED"));

        // 追加关联
        mockMvc.perform(post("/api/contracts/{id}/relations", outsource)
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"relatedContractId":%d,"allocatedAmount":100}
                                """.formatted(sales2)))
                .andExpect(status().isNoContent());

        JsonNode relations = json.readTree(mockMvc.perform(get("/api/contracts/{id}/relations", outsource)
                        .with(user(business))).andReturn().getResponse().getContentAsString());
        assertThat(relations).hasSize(2);
        long relationId = 0;
        for (JsonNode row : relations) {
            if (row.get("contractingContractId").asLong() == sales2) {
                relationId = row.get("id").asLong();
            }
        }
        assertThat(relationId).isPositive();

        // 编辑分配合计到上限
        mockMvc.perform(put("/api/contracts/{id}/relations/{relationId}", outsource, relationId)
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allocatedAmount\":200}"))
                .andExpect(status().isNoContent());

        // 再追加 1 就超额
        mockMvc.perform(post("/api/contracts/{id}/relations", outsource)
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"relatedContractId\":%d,\"allocatedAmount\":1}".formatted(sales3)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RELATION_ALLOCATION_EXCEEDED"));

        // 重复关联同一承揽合同
        mockMvc.perform(post("/api/contracts/{id}/relations", outsource)
                        .with(user(business)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"relatedContractId\":%d,\"allocatedAmount\":1}".formatted(sales2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DUPLICATE_RELATION"));

        // 解除关联
        mockMvc.perform(delete("/api/contracts/{id}/relations/{relationId}", outsource, relationId)
                        .with(user(business)).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/contracts/{id}/relations", outsource).with(user(business)))
                .andExpect(jsonPath("$.length()").value(1));

        // 直接插入的未关联外委在详情中标记
        long orphan = jdbc.queryForObject("""
                insert into contract(contract_code, contract_name, contract_type, contract_direction,
                    supplier_id, original_amount, owner_id, created_by, updated_by)
                values ('HT-ORPHAN','未关联外委','OUTSOURCE','OUT',?,600,?,?,?)
                returning id
                """, Long.class, supplier, business.userId(), business.userId(), business.userId());
        mockMvc.perform(get("/api/contracts/{id}", orphan).with(user(business)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unlinkedOutsource").value(true));
    }

    private long createContract(UserPrincipal user, String body) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/contracts")
                        .with(user(user)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
    }

    private long insertSupplier(String code) {
        return jdbc.queryForObject(
                "insert into counterparty(code, name, is_supplier) values (?,?,true) returning id",
                Long.class, code, code);
    }
}
