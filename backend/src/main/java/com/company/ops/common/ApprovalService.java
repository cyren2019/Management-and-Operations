package com.company.ops.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class ApprovalService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public ApprovalService(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public void record(String docType, long docId, String action, long actorId,
                       String reason, Map<String, Object> snapshot) {
        jdbc.update("insert into approval_record(doc_type, doc_id, action, actor_id, reason, snapshot) " +
                        "values (?,?,?,?,?,cast(? as jsonb))",
                docType, docId, action, actorId, reason, json(snapshot));
    }

    private String json(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("cannot serialize approval snapshot", ex);
        }
    }
}
