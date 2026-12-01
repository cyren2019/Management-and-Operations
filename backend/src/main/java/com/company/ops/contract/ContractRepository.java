package com.company.ops.contract;

import com.company.ops.common.PageResult;
import com.company.ops.scope.ScopeContext;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ContractRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ContractRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageResult<ContractRow> search(ScopeContext scope, String keyword, String type,
                                          String status, Long ownerId, int page, int size) {
        if (!scope.allContracts() && scope.contractIds().isEmpty()) {
            return PageResult.empty(page, size);
        }
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (!scope.allContracts()) {
            where.append(" and c.id in (:ids)");
            params.addValue("ids", scope.contractIds());
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" and (c.contract_code ilike :keyword or c.contract_name ilike :keyword)");
            params.addValue("keyword", "%" + keyword.trim() + "%");
        }
        if (type != null && !type.isBlank()) {
            where.append(" and c.contract_type = :type");
            params.addValue("type", type);
        }
        if (status != null && !status.isBlank()) {
            where.append(" and c.contract_status = :status");
            params.addValue("status", status);
        }
        if (ownerId != null) {
            where.append(" and c.owner_id = :ownerId");
            params.addValue("ownerId", ownerId);
        }

        Long total = jdbc.queryForObject("select count(*) from contract c" + where, params, Long.class);
        params.addValue("limit", size);
        params.addValue("offset", (page - 1) * size);
        List<ContractRow> items = jdbc.query("""
                select c.*, v.current_amount
                from contract c join v_contract_current_amount v on v.contract_id = c.id
                """ + where + " order by c.updated_at desc limit :limit offset :offset",
                params, mapper());
        return new PageResult<>(items, total == null ? 0 : total, page, size);
    }

    public Optional<ContractRow> find(long id) {
        List<ContractRow> rows = jdbc.query("""
                select c.*, v.current_amount
                from contract c join v_contract_current_amount v on v.contract_id = c.id
                where c.id = :id
                """, new MapSqlParameterSource("id", id), mapper());
        return rows.stream().findFirst();
    }

    public long insert(CreateContractRequest request, String code, long userId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("code", code)
                .addValue("name", request.contractName())
                .addValue("type", request.contractType())
                .addValue("direction", request.contractDirection())
                .addValue("customer", request.customerId(), Types.BIGINT)
                .addValue("supplier", request.supplierId(), Types.BIGINT)
                .addValue("signDate", request.signDate(), Types.DATE)
                .addValue("startDate", request.startDate(), Types.DATE)
                .addValue("endDate", request.endDate(), Types.DATE)
                .addValue("amount", request.originalAmount())
                .addValue("taxStatus", request.taxStatus() == null ? "UNCONFIRMED" : request.taxStatus())
                .addValue("owner", request.ownerId())
                .addValue("remark", request.remark())
                .addValue("user", userId);
        return jdbc.queryForObject("""
                insert into contract(contract_code, contract_name, contract_type, contract_direction,
                    customer_id, supplier_id, sign_date, start_date, end_date, original_amount,
                    tax_status, contract_status, owner_id, remark, created_by, updated_by)
                values (:code, :name, :type, :direction, :customer, :supplier, :signDate, :startDate,
                    :endDate, :amount, :taxStatus, 'DRAFT', :owner, :remark, :user, :user)
                returning id
                """, params, Long.class);
    }

    public int update(long id, UpdateContractRequest request, long userId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("name", request.contractName())
                .addValue("type", request.contractType())
                .addValue("direction", request.contractDirection())
                .addValue("customer", request.customerId(), Types.BIGINT)
                .addValue("supplier", request.supplierId(), Types.BIGINT)
                .addValue("signDate", request.signDate(), Types.DATE)
                .addValue("startDate", request.startDate(), Types.DATE)
                .addValue("endDate", request.endDate(), Types.DATE)
                .addValue("amount", request.originalAmount())
                .addValue("taxStatus", request.taxStatus() == null ? "UNCONFIRMED" : request.taxStatus())
                .addValue("owner", request.ownerId())
                .addValue("remark", request.remark())
                .addValue("version", request.version())
                .addValue("user", userId);
        return jdbc.update("""
                update contract set contract_name = :name, contract_type = :type,
                    contract_direction = :direction, customer_id = :customer, supplier_id = :supplier,
                    sign_date = :signDate, start_date = :startDate, end_date = :endDate,
                    original_amount = :amount, tax_status = :taxStatus, owner_id = :owner,
                    remark = :remark, updated_by = :user, updated_at = now(), version = version + 1
                where id = :id and version = :version
                """, params);
    }

    public int updateStatus(long id, String target, String reason, long userId, long version) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("target", target)
                .addValue("reason", reason)
                .addValue("user", userId)
                .addValue("version", version);
        if ("TERMINATED".equals(target)) {
            return jdbc.update("""
                    update contract set contract_status = :target, terminated_at = now(),
                        terminated_by = :user, terminate_reason = :reason,
                        updated_by = :user, updated_at = now(), version = version + 1
                    where id = :id and version = :version
                    """, params);
        }
        if ("COMPLETED".equals(target)) {
            return jdbc.update("""
                    update contract set contract_status = :target, completed_at = now(),
                        updated_by = :user, updated_at = now(), version = version + 1
                    where id = :id and version = :version
                    """, params);
        }
        return jdbc.update("""
                update contract set contract_status = :target, updated_by = :user,
                    updated_at = now(), version = version + 1
                where id = :id and version = :version
                """, params);
    }

    public boolean existsUser(long userId) {
        Long count = jdbc.getJdbcTemplate().queryForObject(
                "select count(*) from app_user where id = ? and status = 'ACTIVE'", Long.class, userId);
        return count != null && count > 0;
    }

    public boolean existsProject(long projectId) {
        Long count = jdbc.getJdbcTemplate().queryForObject(
                "select count(*) from project where id = ?", Long.class, projectId);
        return count != null && count > 0;
    }

    public boolean existsCounterparty(long counterpartyId) {
        Long count = jdbc.getJdbcTemplate().queryForObject(
                "select count(*) from counterparty where id = ?", Long.class, counterpartyId);
        return count != null && count > 0;
    }

    public int countProjectRelations(long contractId) {
        Long count = jdbc.queryForObject(
                "select count(*) from project_contract_relation where contract_id = :id",
                new MapSqlParameterSource("id", contractId), Long.class);
        return count == null ? 0 : count.intValue();
    }

    public List<ContractProjectRow> listProjects(long contractId) {
        return jdbc.query("""
                select r.id, r.project_id, p.project_code, p.project_name, r.relation_type,
                       r.allocated_amount, r.allocated_ratio, r.allocation_method, r.description
                from project_contract_relation r join project p on p.id = r.project_id
                where r.contract_id = :id order by r.created_at
                """, new MapSqlParameterSource("id", contractId),
                (rs, rowNum) -> new ContractProjectRow(
                        rs.getLong("id"),
                        rs.getLong("project_id"),
                        rs.getString("project_code"),
                        rs.getString("project_name"),
                        rs.getString("relation_type"),
                        rs.getBigDecimal("allocated_amount"),
                        rs.getBigDecimal("allocated_ratio"),
                        rs.getString("allocation_method"),
                        rs.getString("description")));
    }

    public Optional<ContractProjectRow> findProjectRelation(long contractId, long projectId) {
        return listProjects(contractId).stream().filter(row -> row.projectId() == projectId).findFirst();
    }

    public void insertProjectRelation(long contractId, ContractProjectRequest request, long userId) {
        jdbc.update("""
                insert into project_contract_relation(project_id, contract_id, relation_type,
                    allocated_amount, allocated_ratio, allocation_method, description, created_by)
                values (:project, :contract, :type, :amount, :ratio, :method, :description, :user)
                """, new MapSqlParameterSource()
                .addValue("project", request.projectId())
                .addValue("contract", contractId)
                .addValue("type", request.relationType())
                .addValue("amount", request.allocatedAmount(), Types.NUMERIC)
                .addValue("ratio", request.allocatedRatio(), Types.NUMERIC)
                .addValue("method", request.allocationMethod())
                .addValue("description", request.description())
                .addValue("user", userId));
    }

    public int updateProjectRelation(long contractId, ContractProjectRequest request) {
        return jdbc.update("""
                update project_contract_relation set relation_type = :type, allocated_amount = :amount,
                    allocated_ratio = :ratio, allocation_method = :method, description = :description
                where contract_id = :contract and project_id = :project
                """, new MapSqlParameterSource()
                .addValue("contract", contractId)
                .addValue("project", request.projectId())
                .addValue("type", request.relationType())
                .addValue("amount", request.allocatedAmount(), Types.NUMERIC)
                .addValue("ratio", request.allocatedRatio(), Types.NUMERIC)
                .addValue("method", request.allocationMethod())
                .addValue("description", request.description()));
    }

    public int deleteProjectRelation(long contractId, long projectId) {
        return jdbc.update("delete from project_contract_relation where contract_id = :contract and project_id = :project",
                new MapSqlParameterSource().addValue("contract", contractId).addValue("project", projectId));
    }

    public List<ContractChangeRow> listChanges(long contractId) {
        return jdbc.query("""
                select * from contract_change where contract_id = :id order by change_no desc
                """, new MapSqlParameterSource("id", contractId), changeMapper());
    }

    public Optional<ContractChangeRow> findChange(long contractId, long changeId) {
        List<ContractChangeRow> rows = jdbc.query(
                "select * from contract_change where id = :id and contract_id = :contract",
                new MapSqlParameterSource().addValue("id", changeId).addValue("contract", contractId),
                changeMapper());
        return rows.stream().findFirst();
    }

    public long insertChange(long contractId, ContractChangeRequest request, long userId) {
        Integer max = jdbc.queryForObject(
                "select coalesce(max(change_no), 0) from contract_change where contract_id = :id",
                new MapSqlParameterSource("id", contractId), Integer.class);
        int changeNo = (max == null ? 0 : max) + 1;
        return jdbc.queryForObject("""
                insert into contract_change(contract_id, change_no, change_type, change_amount,
                    change_date, effective_date, before_amount, after_amount, description, created_by)
                values (:contract, :no, :type, :amount, :date, :effective, :before, :after, :description, :user)
                returning id
                """, new MapSqlParameterSource()
                .addValue("contract", contractId)
                .addValue("no", changeNo)
                .addValue("type", request.changeType())
                .addValue("amount", request.changeAmount())
                .addValue("date", request.changeDate(), Types.DATE)
                .addValue("effective", request.effectiveDate(), Types.DATE)
                .addValue("before", request.beforeAmount(), Types.NUMERIC)
                .addValue("after", request.afterAmount(), Types.NUMERIC)
                .addValue("description", request.description())
                .addValue("user", userId), Long.class);
    }

    public int submitChange(long contractId, long changeId, long userId, long version) {
        return jdbc.update("""
                update contract_change set status = 'SUBMITTED', submitted_by = :user, submitted_at = now(),
                    version = version + 1
                where id = :id and contract_id = :contract and version = :version and status = 'DRAFT'
                """, new MapSqlParameterSource()
                .addValue("id", changeId).addValue("contract", contractId)
                .addValue("user", userId).addValue("version", version));
    }

    public int approveChange(long contractId, long changeId, long userId, long version) {
        return jdbc.update("""
                update contract_change set status = 'APPROVED', approved_by = :user, approved_at = now(),
                    version = version + 1
                where id = :id and contract_id = :contract and version = :version
                  and status = 'SUBMITTED' and submitted_by <> :user
                """, new MapSqlParameterSource()
                .addValue("id", changeId).addValue("contract", contractId)
                .addValue("user", userId).addValue("version", version));
    }

    public int rejectChange(long contractId, long changeId, long userId, long version, String reason) {
        return jdbc.update("""
                update contract_change set status = 'REJECTED', rejected_by = :user, rejected_at = now(),
                    reject_reason = :reason, version = version + 1
                where id = :id and contract_id = :contract and version = :version and status = 'SUBMITTED'
                """, new MapSqlParameterSource()
                .addValue("id", changeId).addValue("contract", contractId)
                .addValue("user", userId).addValue("version", version).addValue("reason", reason));
    }

    private RowMapper<ContractRow> mapper() {
        return (rs, rowNum) -> new ContractRow(
                rs.getLong("id"),
                rs.getString("contract_code"),
                rs.getString("contract_name"),
                rs.getString("contract_type"),
                rs.getString("contract_direction"),
                nullableLong(rs, "customer_id"),
                nullableLong(rs, "supplier_id"),
                rs.getObject("sign_date", LocalDate.class),
                rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class),
                rs.getBigDecimal("original_amount"),
                rs.getBigDecimal("current_amount"),
                rs.getString("tax_status"),
                rs.getString("contract_status"),
                rs.getLong("owner_id"),
                rs.getObject("completed_at", OffsetDateTime.class),
                rs.getObject("terminated_at", OffsetDateTime.class),
                nullableLong(rs, "terminated_by"),
                rs.getString("terminate_reason"),
                rs.getString("remark"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getLong("version"));
    }

    private RowMapper<ContractChangeRow> changeMapper() {
        return (rs, rowNum) -> new ContractChangeRow(
                rs.getLong("id"),
                rs.getInt("change_no"),
                rs.getString("change_type"),
                rs.getBigDecimal("change_amount"),
                rs.getObject("change_date", LocalDate.class),
                rs.getObject("effective_date", LocalDate.class),
                rs.getString("status"),
                rs.getBigDecimal("before_amount"),
                rs.getBigDecimal("after_amount"),
                rs.getString("description"),
                nullableLong(rs, "submitted_by"),
                rs.getObject("submitted_at", OffsetDateTime.class),
                nullableLong(rs, "approved_by"),
                rs.getObject("approved_at", OffsetDateTime.class),
                nullableLong(rs, "rejected_by"),
                rs.getObject("rejected_at", OffsetDateTime.class),
                rs.getString("reject_reason"),
                rs.getLong("version"));
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).longValue();
    }
}
