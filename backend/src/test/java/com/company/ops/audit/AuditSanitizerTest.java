package com.company.ops.audit;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuditSanitizerTest {

    private final AuditSanitizer sanitizer = new AuditSanitizer();

    @Test
    void userProjectionDropsPasswordAndPii() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("username", "zhangsan");
        data.put("display_name", "张三");
        data.put("password_hash", "$2a$10$secret");
        data.put("phone", "13812345678");
        data.put("email", "zhangsan@example.com");
        data.put("status", "ACTIVE");

        Map<String, Object> result = sanitizer.sanitize("USER", data);

        assertThat(result).containsEntry("username", "zhangsan")
                .containsEntry("display_name", "张三")
                .containsEntry("status", "ACTIVE");
        assertThat(result).doesNotContainKeys("password_hash", "phone", "email");
    }

    @Test
    void counterpartyPiiIsMasked() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", "客户A");
        data.put("tax_no", "91310000MA1K123456");
        data.put("contact_phone", "13812345678");
        data.put("address", "上海市浦东新区");
        data.put("is_customer", true);

        Map<String, Object> result = sanitizer.sanitize("COUNTERPARTY", data);

        assertThat(result).containsEntry("name", "客户A")
                .containsEntry("is_customer", true);
        assertThat(result.get("tax_no")).isEqualTo("***");
        assertThat(result.get("address")).isEqualTo("***");
        assertThat(result.get("contact_phone")).isNotEqualTo("13812345678");
    }

    @Test
    void unknownEntityStillDropsSecrets() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", "x");
        data.put("password_hash", "secret");
        data.put("token", "abc");
        data.put("note", "ok");

        Map<String, Object> result = sanitizer.sanitize("UNKNOWN", data);

        assertThat(result).containsEntry("name", "x").containsEntry("note", "ok");
        assertThat(result).doesNotContainKeys("password_hash", "token");
    }
}
