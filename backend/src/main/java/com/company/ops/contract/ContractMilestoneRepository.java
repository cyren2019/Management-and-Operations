package com.company.ops.contract;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class ContractMilestoneRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ContractMilestoneRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<MilestoneRow> list(long contractId) {
        return jdbc.query("""
                select id, contract_id, seq_no, milestone_type, milestone_name, planned_date,
                       planned_amount, completed, completed_date, acceptance_result, remark, created_at
                  from contract_milestone
                 where contract_id = :contractId
                 order by seq_no
                """, new MapSqlParameterSource("contractId", contractId), mapper());
    }

    public Optional<MilestoneRow> find(long contractId, long milestoneId) {
        return jdbc.query("""
                select id, contract_id, seq_no, milestone_type, milestone_name, planned_date,
                       planned_amount, completed, completed_date, acceptance_result, remark, created_at
                  from contract_milestone
                 where id = :id and contract_id = :contractId
                """, new MapSqlParameterSource()
                .addValue("id", milestoneId)
                .addValue("contractId", contractId), mapper()).stream().findFirst();
    }

    public int nextSeqNo(long contractId) {
        Integer max = jdbc.queryForObject(
                "select coalesce(max(seq_no), 0) from contract_milestone where contract_id = :contractId",
                new MapSqlParameterSource("contractId", contractId), Integer.class);
        return (max == null ? 0 : max) + 1;
    }

    public boolean existsTypeInRange(long contractId, String type, LocalDate from, LocalDate toExclusive) {
        Long count = jdbc.queryForObject("""
                select count(*) from contract_milestone
                 where contract_id = :contractId and milestone_type = :type
                   and planned_date >= :from and planned_date < :to
                """, new MapSqlParameterSource()
                .addValue("contractId", contractId)
                .addValue("type", type)
                .addValue("from", from, Types.DATE)
                .addValue("to", toExclusive, Types.DATE), Long.class);
        return count != null && count > 0;
    }

    public long insert(long contractId, int seqNo, MilestoneRequest request, long userId) {
        return jdbc.queryForObject("""
                insert into contract_milestone(contract_id, seq_no, milestone_type, milestone_name,
                    planned_date, planned_amount, completed, completed_date, acceptance_result, remark, created_by)
                values (:contractId, :seqNo, :type, :name, :date, :amount, :completed, :completedDate,
                    :acceptance, :remark, :user)
                returning id
                """, params(contractId, seqNo, request).addValue("user", userId), Long.class);
    }

    public int update(long contractId, long milestoneId, MilestoneRequest request) {
        return jdbc.update("""
                update contract_milestone
                   set milestone_type = :type, milestone_name = :name, planned_date = :date,
                       planned_amount = :amount, completed = :completed, completed_date = :completedDate,
                       acceptance_result = :acceptance, remark = :remark
                 where id = :id and contract_id = :contractId
                """, params(contractId, null, request).addValue("id", milestoneId));
    }

    public boolean hasCashReference(long milestoneId) {
        Long count = jdbc.queryForObject(
                "select count(*) from cash_record where milestone_id = :id",
                new MapSqlParameterSource("id", milestoneId), Long.class);
        return count != null && count > 0;
    }

    public int delete(long contractId, long milestoneId) {
        return jdbc.update("""
                delete from contract_milestone where id = :id and contract_id = :contractId
                """, new MapSqlParameterSource()
                .addValue("id", milestoneId)
                .addValue("contractId", contractId));
    }

    private MapSqlParameterSource params(long contractId, Integer seqNo, MilestoneRequest request) {
        boolean completed = Boolean.TRUE.equals(request.completed());
        LocalDate completedDate = request.completedDate();
        if (completed && completedDate == null) {
            completedDate = LocalDate.now();
        }
        if (!completed) {
            completedDate = null;
        }
        return new MapSqlParameterSource()
                .addValue("contractId", contractId)
                .addValue("seqNo", seqNo, Types.INTEGER)
                .addValue("type", request.milestoneType())
                .addValue("name", request.milestoneName())
                .addValue("date", request.plannedDate(), Types.DATE)
                .addValue("amount", request.plannedAmount(), Types.NUMERIC)
                .addValue("completed", completed)
                .addValue("completedDate", completedDate, Types.DATE)
                .addValue("acceptance", request.acceptanceResult())
                .addValue("remark", request.remark());
    }

    private RowMapper<MilestoneRow> mapper() {
        return (rs, rowNum) -> new MilestoneRow(
                rs.getLong("id"),
                rs.getLong("contract_id"),
                rs.getInt("seq_no"),
                rs.getString("milestone_type"),
                rs.getString("milestone_name"),
                rs.getObject("planned_date", LocalDate.class),
                rs.getBigDecimal("planned_amount"),
                rs.getBoolean("completed"),
                rs.getObject("completed_date", LocalDate.class),
                rs.getString("acceptance_result"),
                rs.getString("remark"),
                rs.getObject("created_at", OffsetDateTime.class));
    }
}
