package com.company.ops.common;

import com.company.ops.audit.AuditSanitizer;
import com.company.ops.identity.CurrentUser;
import com.company.ops.identity.UserPrincipal;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Map;

@Service
public class AuditService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final AuditSanitizer sanitizer;

    public AuditService(JdbcTemplate jdbc, ObjectMapper objectMapper, AuditSanitizer sanitizer) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.sanitizer = sanitizer;
    }

    public void record(String action, String bizType, Long bizId,
                       Map<String, Object> before, Map<String, Object> after) {
        UserPrincipal principal = CurrentUser.principal();
        HttpServletRequest request = currentRequest();
        jdbc.update("insert into audit_log(user_id, username, action, biz_type, biz_id, before_data, " +
                        "after_data, ip, user_agent) values (?,?,?,?,?,cast(? as jsonb),cast(? as jsonb),?,?)",
                principal.userId(),
                principal.username(),
                action,
                bizType,
                bizId,
                json(sanitizer.sanitize(bizType, before)),
                json(sanitizer.sanitize(bizType, after)),
                request == null ? null : request.getRemoteAddr(),
                request == null ? null : request.getHeader("User-Agent"));
    }

    private String json(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize audit payload", ex);
        }
    }

    private HttpServletRequest currentRequest() {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            return servletAttributes.getRequest();
        }
        return null;
    }
}
