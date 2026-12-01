package com.company.ops.fund;

import com.company.ops.common.PageResult;
import com.company.ops.scope.ScopeContext;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class CashRecordRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public CashRecordRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageResult<CashRecordRow> search(ScopeContext scope, Long contractId, LocalDate from,
                                            LocalDate to, String direction, String cashType,
                                            int page, int size) {
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        where.append(cashScope(scope, "cr", params));
        if (contractId != null) {
            where.append(" and cr.contract_id = :contractId");
            params.addValue("contractId", contractId);
        }
        if (from != null) {
            where.append(" and cr.transaction_date >= :from");
            params.addValue("from", from, Types.DATE);
        }
        if (to != null) {
            where.append(" and cr.transaction_date <= :to");
            params.addValue("to", to, Types.DATE);
        }
        if (direction != null && !direction.isBlank()) {
            where.append(" and cr.direction = :direction");
            params.addValue("direction", direction);
        }
        if (cashType != null && !cashType.isBlank()) {
            where.append(" and cr.cash_type = :cashType");
            params.addValue("cashType", cashType);
        }

        Long total = jdbc.queryForObject("select count(*) from cash_record cr" + where,
                params, Long.class);
        params.addValue("limit", size);
        params.addValue("offset", (page - 1) * size);
        List<CashRecordRow> items = jdbc.query("""
                select cr.id, cr.cash_code, cr.direction, cr.cash_type,
                       cr.project_id, p.project_name,
                       cr.contract_id, c.contract_code, c.contract_name,
                       cr.counterparty_id, cp.name as counterparty_name, cr.milestone_id,
                       cr.amount, cr.transaction_date, cr.payment_method, cr.status,
                       cr.voided_at, cr.void_reason, cr.reversal_of_id, cr.is_opening,
                       cr.description, cr.created_at, cr.updated_at, cr.version
                  from cash_record cr
                  left join contract c on c.id = cr.contract_id
                  left join project p on p.id = cr.project_id
                  left join counterparty cp on cp.id = cr.counterparty_id
                """ + where + " order by cr.transaction_date desc, cr.id desc limit :limit offset :offset",
                params, mapper());
        return new PageResult<>(items, total == null ? 0 : total, page, size);
    }

    public Optional<CashRecordRow> find(long id) {
        return jdbc.query("""
                select cr.id, cr.cash_code, cr.direction, cr.cash_type,
                       cr.project_id, p.project_name,
                       cr.contract_id, c.contract_code, c.contract_name,
                       cr.counterparty_id, cp.name as counterparty_name, cr.milestone_id,
                       cr.amount, cr.transaction_date, cr.payment_method, cr.status,
                       cr.voided_at, cr.void_reason, cr.reversal_of_id, cr.is_opening,
                       cr.description, cr.created_at, cr.updated_at, cr.version
                  from cash_record cr
                  left join contract c on c.id = cr.contract_id
                  left join project p on p.id = cr.project_id
                  left join counterparty cp on cp.id = cr.counterparty_id
                 where cr.id = :id
                """, new MapSqlParameterSource("id", id), mapper()).stream().findFirst();
    }

    public long insertNew(String code, String direction, String cashType, Long projectId,
                          long contractId, Long counterpartyId, Long milestoneId,
                          BigDecimal amount, LocalDate date, String method, String description,
                          Long reversalOfId, long userId) {
        return jdbc.queryForObject("""
                insert into cash_record(cash_code, direction, cash_type, project_id, contract_id,
                    counterparty_id, milestone_id, amount, transaction_date, payment_method,
                    status, description, is_opening, reversal_of_id, created_by)
                values (:code, :direction, :cashType, :project, :contract, :counterparty, :milestone,
                    :amount, :date, :method, 'ACTIVE', :description, false, :reversalOf, :user)
                returning id
                """, new MapSqlParameterSource()
                .addValue("code", code)
                .addValue("direction", direction)
                .addValue("cashType", cashType)
                .addValue("project", projectId)
                .addValue("contract", contractId)
                .addValue("counterparty", counterpartyId)
                .addValue("milestone", milestoneId)
                .addValue("amount", amount, Types.NUMERIC)
                .addValue("date", date, Types.DATE)
                .addValue("method", method)
                .addValue("description", description)
                .addValue("reversalOf", reversalOfId)
                .addValue("user", userId), Long.class);
    }

    public int update(long id, CashRecordUpdateRequest request) {
        return jdbc.update("""
                update cash_record
                   set project_id = :project, milestone_id = :milestone, cash_type = :cashType,
                       amount = :amount, transaction_date = :date, payment_method = :method,
                       description = :description, updated_at = now(), version = version + 1
                 where id = :id and version = :version and status = 'ACTIVE'
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("project", request.projectId())
                .addValue("milestone", request.milestoneId())
                .addValue("cashType", request.cashType())
                .addValue("amount", request.amount(), Types.NUMERIC)
                .addValue("date", request.transactionDate(), Types.DATE)
                .addValue("method", request.paymentMethod())
                .addValue("description", request.description())
                .addValue("version", request.version()));
    }

    public int voidRecord(long id, long version, String reason, long userId) {
        return jdbc.update("""
                update cash_record
                   set status = 'VOID', voided_at = now(), voided_by = :user, void_reason = :reason,
                       updated_at = now(), version = version + 1
                 where id = :id and version = :version and status = 'ACTIVE'
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("version", version)
                .addValue("reason", reason)
                .addValue("user", userId));
    }

    public boolean hasActiveReversal(long id) {
        Long count = jdbc.queryForObject("""
                select count(*) from cash_record
                 where reversal_of_id = :id and status = 'ACTIVE'
                """, new MapSqlParameterSource("id", id), Long.class);
        return count != null && count > 0;
    }

    /** ACTIVE OUT payments for one contract, including opening; red-letter net. */
    public BigDecimal sumActiveOut(long contractId, Long excludeId) {
        String exclude = excludeId == null ? "" : " and id <> :excludeId";
        MapSqlParameterSource params = new MapSqlParameterSource("contractId", contractId);
        if (excludeId != null) {
            params.addValue("excludeId", excludeId);
        }
        BigDecimal sum = jdbc.queryForObject("""
                select coalesce(sum(amount), 0)
                  from cash_record
                 where contract_id = :contractId
                   and direction = 'OUT'
                   and status = 'ACTIVE'
                """ + exclude, params, BigDecimal.class);
        return sum == null ? BigDecimal.ZERO : sum;
    }

    public CashSummaryRow summary(ScopeContext scope, long contractId) {
        MapSqlParameterSource params = new MapSqlParameterSource("contractId", contractId);
        String scopeSql = cashScope(scope, "cr", params);
        return jdbc.queryForObject("""
                select coalesce(sum(case when cr.direction = 'IN' then cr.amount else 0 end), 0) as total_in,
                       coalesce(sum(case when cr.direction = 'OUT' then cr.amount else 0 end), 0) as total_out
                  from cash_record cr
                 where cr.contract_id = :contractId
                   and cr.status = 'ACTIVE'
                """ + scopeSql, params,
                (rs, rowNum) -> new CashSummaryRow(
                        rs.getBigDecimal("total_in"),
                        rs.getBigDecimal("total_out")));
    }

    private String cashScope(ScopeContext scope, String alias, MapSqlParameterSource params) {
        if (scope.allContracts() || scope.allProjects()) {
            return "";
        }
        StringBuilder clause = new StringBuilder();
        if (!scope.contractIds().isEmpty()) {
            clause.append(alias).append(".contract_id in (:contractIds)");
            params.addValue("contractIds", scope.contractIds());
        }
        if (!scope.projectIds().isEmpty()) {
            if (clause.length() > 0) {
                clause.append(" or ");
            }
            clause.append(alias).append(".project_id in (:projectIds)");
            params.addValue("projectIds", scope.projectIds());
        }
        return clause.length() == 0 ? " and 1 = 0" : " and (" + clause + ")";
    }

    private RowMapper<CashRecordRow> mapper() {
        return (rs, rowNum) -> new CashRecordRow(
                rs.getLong("id"),
                rs.getString("cash_code"),
                rs.getString("direction"),
                rs.getString("cash_type"),
                nullableLong(rs, "project_id"),
                rs.getString("project_name"),
                nullableLong(rs, "contract_id"),
                rs.getString("contract_code"),
                rs.getString("contract_name"),
                nullableLong(rs, "counterparty_id"),
                rs.getString("counterparty_name"),
                nullableLong(rs, "milestone_id"),
                rs.getBigDecimal("amount"),
                rs.getObject("transaction_date", LocalDate.class),
                rs.getString("payment_method"),
                rs.getString("status"),
                rs.getObject("voided_at", OffsetDateTime.class),
                rs.getString("void_reason"),
                nullableLong(rs, "reversal_of_id"),
                rs.getBoolean("is_opening"),
                rs.getString("description"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getLong("version"));
    }

    private Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).longValue();
    }
}
