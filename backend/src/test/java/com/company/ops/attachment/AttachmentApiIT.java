package com.company.ops.attachment;

import com.company.ops.IntegrationTestBase;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class AttachmentApiIT extends IntegrationTestBase {

    private static final byte[] CONTENT = "hello attachment".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private ObjectMapper json;

    @Test
    void projectAttachmentLifecycle() throws Exception {
        UserPrincipal pm = createUser("attach_pm", "PROJECT_MANAGER");
        UserPrincipal otherPm = createUser("attach_other_pm", "PROJECT_MANAGER");
        UserPrincipal business = createUser("attach_business", "BUSINESS");
        long projectId = insertProject("ATTACH_PROJECT", "SALES", pm.userId());

        MockMultipartFile file = new MockMultipartFile(
                "file", "报价单.txt", "text/plain", CONTENT);
        MvcResult created = mockMvc.perform(multipart("/api/attachments")
                        .file(file)
                        .param("bizType", "PROJECT")
                        .param("bizId", String.valueOf(projectId))
                        .with(user(pm)).with(csrf()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fileName").value("报价单.txt"))
                .andExpect(jsonPath("$.sizeBytes").value(CONTENT.length))
                .andReturn();
        JsonNode attachment = json.readTree(created.getResponse().getContentAsString());
        long attachmentId = attachment.get("id").asLong();
        assertThat(attachment.get("contentHash").asText()).hasSize(64);

        // Identical content on the same object deduplicates to the existing row.
        MockMultipartFile duplicate = new MockMultipartFile(
                "file", "报价单-副本.txt", "text/plain", CONTENT);
        mockMvc.perform(multipart("/api/attachments")
                        .file(duplicate)
                        .param("bizType", "PROJECT")
                        .param("bizId", String.valueOf(projectId))
                        .with(user(pm)).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(attachmentId));

        mockMvc.perform(get("/api/attachments")
                        .param("bizType", "PROJECT")
                        .param("bizId", String.valueOf(projectId))
                        .with(user(pm)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/attachments/" + attachmentId + "/download").with(user(pm)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(content().bytes(CONTENT));

        // Another project manager cannot see or add attachments to this project.
        mockMvc.perform(get("/api/attachments/" + attachmentId + "/download").with(user(otherPm)))
                .andExpect(status().isNotFound());
        mockMvc.perform(multipart("/api/attachments")
                        .file(new MockMultipartFile("file", "x.txt", "text/plain", "other".getBytes(StandardCharsets.UTF_8)))
                        .param("bizType", "PROJECT")
                        .param("bizId", String.valueOf(projectId))
                        .with(user(otherPm)).with(csrf()))
                .andExpect(status().isNotFound());

        // BUSINESS can view projects but has no project.update, so upload is denied.
        mockMvc.perform(multipart("/api/attachments")
                        .file(new MockMultipartFile("file", "y.txt", "text/plain", "biz".getBytes(StandardCharsets.UTF_8)))
                        .param("bizType", "PROJECT")
                        .param("bizId", String.valueOf(projectId))
                        .with(user(business)).with(csrf()))
                .andExpect(status().isForbidden());

        mockMvc.perform(multipart("/api/attachments")
                        .file(new MockMultipartFile("file", "z.txt", "text/plain", "asset".getBytes(StandardCharsets.UTF_8)))
                        .param("bizType", "ASSET")
                        .param("bizId", "1")
                        .with(user(pm)).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_BIZ_TYPE"));

        Long audits = jdbc.queryForObject(
                "select count(*) from audit_log where biz_type = 'ATTACHMENT' and biz_id = ?",
                Long.class, attachmentId);
        assertThat(audits).isNotNull().isGreaterThanOrEqualTo(1);

        mockMvc.perform(delete("/api/attachments/" + attachmentId).with(user(pm)).with(csrf()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/attachments")
                        .param("bizType", "PROJECT")
                        .param("bizId", String.valueOf(projectId))
                        .with(user(pm)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(get("/api/attachments/" + attachmentId + "/download").with(user(pm)))
                .andExpect(status().isNotFound());

        String deletedAt = jdbc.queryForObject(
                "select deleted_at::text from attachment where id = ?", String.class, attachmentId);
        assertThat(deletedAt).isNotNull();
    }

    @Test
    void contractAttachmentUsesContractScope() throws Exception {
        UserPrincipal owner = createUser("attach_contract_owner", "BUSINESS");
        UserPrincipal outsider = createUser("attach_contract_outsider", "PROJECT_MANAGER");
        long customerId = insertCustomer("ATT_CUSTOMER");
        long contractId = jdbc.queryForObject("""
                insert into contract(contract_code, contract_name, contract_type, contract_direction,
                    customer_id, original_amount, owner_id)
                values ('ATT-C-001', '附件合同', 'SALES', 'IN', ?, 1000, ?)
                returning id
                """, Long.class, customerId, owner.userId());

        mockMvc.perform(multipart("/api/attachments")
                        .file(new MockMultipartFile("file", "合同.pdf", "application/pdf",
                                "%PDF-1.4".getBytes(StandardCharsets.UTF_8)))
                        .param("bizType", "CONTRACT")
                        .param("bizId", String.valueOf(contractId))
                        .with(user(owner)).with(csrf()))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/attachments")
                        .param("bizType", "CONTRACT")
                        .param("bizId", String.valueOf(contractId))
                        .with(user(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/attachments")
                        .param("bizType", "CONTRACT")
                        .param("bizId", String.valueOf(contractId))
                        .with(user(outsider)))
                .andExpect(status().isNotFound());
    }
}
