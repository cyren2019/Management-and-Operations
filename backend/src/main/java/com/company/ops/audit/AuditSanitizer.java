package com.company.ops.audit;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Builds the before/after payload for audit_log. Entity projections are
 * allowlists; a global denylist and PII masking apply even when no projection
 * is registered.
 */
@Component
public class AuditSanitizer {

    private static final Set<String> DENY = Set.of(
            "password_hash", "passwordhash", "password", "token", "access_token",
            "accesstoken", "refresh_token", "refreshtoken", "session_id", "sessionid",
            "authorization", "secret");

    private static final Set<String> PII = Set.of(
            "phone", "mobile", "email", "tax_no", "taxno", "contact_phone",
            "contactphone", "contact_name", "contactname", "address");

    private static final Map<String, Set<String>> ALLOW = Map.of(
            "USER", Set.of("id", "username", "display_name", "displayname", "status", "roles"),
            "CONTRACT", Set.of("id", "contract_code", "contractcode", "contract_name",
                    "contractname", "contract_type", "contracttype", "contract_direction",
                    "contractdirection", "original_amount", "originalamount", "current_amount",
                    "currentamount", "contract_status", "contractstatus", "customer_id",
                    "customerid", "supplier_id", "supplierid"),
            "COUNTERPARTY", Set.of("id", "code", "name", "is_customer", "iscustomer",
                    "is_supplier", "issupplier", "status", "tax_no", "taxno", "contact_phone",
                    "contactphone", "contact_name", "contactname", "address"),
            "PROJECT", Set.of("id", "project_code", "projectcode", "project_name",
                    "projectname", "project_type", "projecttype", "project_status",
                    "projectstatus", "manager_id", "managerid"),
            "PROJECT_PROGRESS", Set.of("id", "period", "progress_percent", "progresspercent",
                    "remark", "project_id", "projectid"),
            "ROLE", Set.of("id", "code", "name", "permissions"),
            "ATTACHMENT", Set.of("id", "biz_type", "biztype", "biz_id", "bizid", "file_name",
                    "filename", "content_type", "contenttype", "content_hash", "contenthash",
                    "size_bytes", "sizebytes", "uploaded_by", "uploadedby", "deleted_at",
                    "deletedat")
    );

    public Map<String, Object> sanitize(String entity, Map<String, Object> data) {
        if (data == null || data.isEmpty()) {
            return Map.of();
        }
        Set<String> allow = entity == null ? null : ALLOW.get(entity.toUpperCase(Locale.ROOT));
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            String key = entry.getKey();
            String normalized = key.toLowerCase(Locale.ROOT);
            if (DENY.contains(normalized)) {
                continue;
            }
            if (allow != null && !allow.contains(normalized)) {
                continue;
            }
            out.put(key, PII.contains(normalized) ? mask(normalized, entry.getValue()) : entry.getValue());
        }
        return out;
    }

    private Object mask(String key, Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value);
        return switch (key) {
            case "phone", "mobile", "contact_phone", "contactphone" -> maskPhone(text);
            case "email" -> maskEmail(text);
            default -> "***";
        };
    }

    private String maskPhone(String value) {
        if (value.length() <= 4) {
            return "***";
        }
        return value.substring(0, 3) + "****" + value.substring(value.length() - 2);
    }

    private String maskEmail(String value) {
        int at = value.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return value.charAt(0) + "***" + value.substring(at);
    }
}
