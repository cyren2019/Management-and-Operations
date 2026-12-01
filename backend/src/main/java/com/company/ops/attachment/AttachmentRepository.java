package com.company.ops.attachment;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class AttachmentRepository {

    private final JdbcTemplate jdbc;

    public AttachmentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AttachmentRow> findActive(long id) {
        List<AttachmentRow> rows = jdbc.query("""
                select id, biz_type, biz_id, file_name, content_type, size_bytes, content_hash,
                       uploaded_by, created_at
                from attachment where id = ? and deleted_at is null
                """, mapper(), id);
        return rows.stream().findFirst();
    }

    public List<AttachmentRow> listActive(String bizType, long bizId) {
        return jdbc.query("""
                select id, biz_type, biz_id, file_name, content_type, size_bytes, content_hash,
                       uploaded_by, created_at
                from attachment
                where biz_type = ? and biz_id = ? and deleted_at is null
                order by created_at desc
                """, mapper(), bizType, bizId);
    }

    public Optional<AttachmentRow> findActiveByHash(String bizType, long bizId, String contentHash) {
        List<AttachmentRow> rows = jdbc.query("""
                select id, biz_type, biz_id, file_name, content_type, size_bytes, content_hash,
                       uploaded_by, created_at
                from attachment
                where biz_type = ? and biz_id = ? and content_hash = ? and deleted_at is null
                """, mapper(), bizType, bizId, contentHash);
        return rows.stream().findFirst();
    }

    public AttachmentRow insert(String bizType, long bizId, String fileName, String contentType,
                                long sizeBytes, String contentHash, long uploadedBy) {
        String storageKey = bizType.toLowerCase(java.util.Locale.ROOT) + "/" + bizId + "/"
                + UUID.randomUUID();
        long id = jdbc.queryForObject("""
                insert into attachment(biz_type, biz_id, file_name, storage_key, content_hash,
                    content_type, size_bytes, uploaded_by)
                values (?,?,?,?,?,?,?,?)
                returning id
                """, Long.class, bizType, bizId, fileName, storageKey, contentHash,
                contentType, sizeBytes, uploadedBy);
        return findActive(id).orElseThrow(() -> new IllegalStateException("attachment vanished"));
    }

    public int softDelete(long id) {
        return jdbc.update("update attachment set deleted_at = now() where id = ? and deleted_at is null",
                id);
    }

    public boolean projectExists(long projectId) {
        return exists("select count(*) from project where id = ?", projectId);
    }

    public boolean contractExists(long contractId) {
        return exists("select count(*) from contract where id = ?", contractId);
    }

    /** Contract that owns a change line, or empty when the change does not exist. */
    public Optional<Long> contractIdForChange(long changeId) {
        List<Long> rows = jdbc.queryForList(
                "select contract_id from contract_change where id = ?", Long.class, changeId);
        return rows.stream().findFirst();
    }

    private boolean exists(String sql, long id) {
        Long count = jdbc.queryForObject(sql, Long.class, id);
        return count != null && count > 0;
    }

    private RowMapper<AttachmentRow> mapper() {
        return (rs, rowNum) -> new AttachmentRow(
                rs.getLong("id"),
                rs.getString("biz_type"),
                rs.getLong("biz_id"),
                rs.getString("file_name"),
                rs.getString("content_type"),
                rs.getLong("size_bytes"),
                rs.getString("content_hash"),
                nullableLong(rs, "uploaded_by"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).longValue();
    }
}
