package com.company.ops.counterparty;

import com.company.ops.common.PageResult;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class CounterpartyRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public CounterpartyRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageResult<CounterpartyRow> search(String keyword, String role, String status,
                                              int page, int size) {
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" and (code ilike :keyword or name ilike :keyword)");
            params.addValue("keyword", "%" + keyword.trim() + "%");
        }
        if ("customer".equalsIgnoreCase(role)) {
            where.append(" and is_customer = true");
        } else if ("supplier".equalsIgnoreCase(role)) {
            where.append(" and is_supplier = true");
        }
        if (status != null && !status.isBlank()) {
            where.append(" and status = :status");
            params.addValue("status", status);
        }
        Long total = jdbc.queryForObject("select count(*) from counterparty" + where, params, Long.class);
        params.addValue("limit", size);
        params.addValue("offset", (page - 1) * size);
        List<CounterpartyRow> items = jdbc.query("select * from counterparty" + where +
                        " order by name limit :limit offset :offset",
                params, mapper());
        return new PageResult<>(items, total == null ? 0 : total, page, size);
    }

    public Optional<CounterpartyRow> find(long id) {
        return jdbc.query("select * from counterparty where id = :id",
                new MapSqlParameterSource("id", id), mapper()).stream().findFirst();
    }

    public long insert(CounterpartyRequest request, String code, long userId) {
        return jdbc.queryForObject("""
                insert into counterparty(code, name, short_name, is_customer, is_supplier,
                    contact_name, contact_phone, email, address, tax_no, remark, created_by)
                values (:code, :name, :shortName, :customer, :supplier, :contactName, :contactPhone,
                    :email, :address, :taxNo, :remark, :user)
                returning id
                """, params(request).addValue("code", code).addValue("user", userId), Long.class);
    }

    public int update(long id, CounterpartyRequest request, long version) {
        return jdbc.update("""
                update counterparty set name = :name, short_name = :shortName,
                    is_customer = :customer, is_supplier = :supplier, contact_name = :contactName,
                    contact_phone = :contactPhone, email = :email, address = :address, tax_no = :taxNo,
                    remark = :remark, updated_at = now(), version = version + 1
                where id = :id and version = :version
                """, params(request).addValue("id", id).addValue("version", version));
    }

    public boolean codeExists(String code) {
        Long count = jdbc.queryForObject("select count(*) from counterparty where code = :code",
                new MapSqlParameterSource("code", code), Long.class);
        return count != null && count > 0;
    }

    public int updateStatus(long id, String status, long version) {
        return jdbc.update("update counterparty set status = :status, updated_at = now(), " +
                        "version = version + 1 where id = :id and version = :version",
                new MapSqlParameterSource().addValue("id", id).addValue("status", status)
                        .addValue("version", version));
    }

    private MapSqlParameterSource params(CounterpartyRequest request) {
        return new MapSqlParameterSource()
                .addValue("name", request.name())
                .addValue("shortName", request.shortName())
                .addValue("customer", request.customer())
                .addValue("supplier", request.supplier())
                .addValue("contactName", request.contactName())
                .addValue("contactPhone", request.contactPhone())
                .addValue("email", request.email())
                .addValue("address", request.address())
                .addValue("taxNo", request.taxNo())
                .addValue("remark", request.remark());
    }

    private RowMapper<CounterpartyRow> mapper() {
        return (rs, rowNum) -> new CounterpartyRow(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("short_name"),
                rs.getBoolean("is_customer"),
                rs.getBoolean("is_supplier"),
                rs.getString("contact_name"),
                rs.getString("contact_phone"),
                rs.getString("email"),
                rs.getString("address"),
                rs.getString("tax_no"),
                rs.getString("status"),
                rs.getString("remark"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getLong("version"));
    }
}
