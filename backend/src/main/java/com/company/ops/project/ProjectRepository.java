package com.company.ops.project;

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
public class ProjectRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ProjectRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageResult<ProjectRow> search(ScopeContext scope, String keyword, String type,
                                         String status, Long managerId, int page, int size) {
        if (!scope.allProjects() && scope.projectIds().isEmpty()) {
            return PageResult.empty(page, size);
        }
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (!scope.allProjects()) {
            where.append(" and p.id in (:ids)");
            params.addValue("ids", scope.projectIds());
        }
        if (keyword != null && !keyword.isBlank()) {
            where.append(" and (p.project_code ilike :keyword or p.project_name ilike :keyword)");
            params.addValue("keyword", "%" + keyword.trim() + "%");
        }
        if (type != null && !type.isBlank()) {
            where.append(" and p.project_type = :type");
            params.addValue("type", type);
        }
        if (status != null && !status.isBlank()) {
            where.append(" and p.project_status = :status");
            params.addValue("status", status);
        }
        if (managerId != null) {
            where.append(" and p.manager_id = :managerId");
            params.addValue("managerId", managerId);
        }

        Long total = jdbc.queryForObject("select count(*) from project p" + where, params, Long.class);
        params.addValue("limit", size);
        params.addValue("offset", (page - 1) * size);
        List<ProjectRow> items = jdbc.query(
                "select p.* from project p" + where + " order by p.updated_at desc limit :limit offset :offset",
                params, mapper());
        return new PageResult<>(items, total == null ? 0 : total, page, size);
    }

    public Optional<ProjectRow> find(long id) {
        List<ProjectRow> rows = jdbc.query("select p.* from project p where p.id = :id",
                new MapSqlParameterSource("id", id), mapper());
        return rows.stream().findFirst();
    }

    public long insert(CreateProjectRequest request, String code, long userId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("code", code)
                .addValue("name", request.projectName())
                .addValue("type", request.projectType())
                .addValue("manager", request.managerId())
                .addValue("customer", request.customerId(), Types.BIGINT)
                .addValue("source", request.projectSource())
                .addValue("plannedStart", request.plannedStartDate(), Types.DATE)
                .addValue("plannedEnd", request.plannedEndDate(), Types.DATE)
                .addValue("goal", request.projectGoal())
                .addValue("description", request.description())
                .addValue("user", userId);
        return jdbc.queryForObject("""
                insert into project(project_code, project_name, project_type, project_status,
                    department_id, manager_id, customer_id, project_source,
                    planned_start_date, planned_end_date, project_goal, description,
                    created_by, updated_by)
                values (:code, :name, :type, 'PENDING', 1, :manager, :customer, :source,
                    :plannedStart, :plannedEnd, :goal, :description, :user, :user)
                returning id
                """, params, Long.class);
    }

    public int update(long id, UpdateProjectRequest request, long userId) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("name", request.projectName())
                .addValue("type", request.projectType())
                .addValue("manager", request.managerId())
                .addValue("customer", request.customerId(), Types.BIGINT)
                .addValue("source", request.projectSource())
                .addValue("plannedStart", request.plannedStartDate(), Types.DATE)
                .addValue("plannedEnd", request.plannedEndDate(), Types.DATE)
                .addValue("goal", request.projectGoal())
                .addValue("description", request.description())
                .addValue("version", request.version())
                .addValue("user", userId);
        return jdbc.update("""
                update project set project_name = :name, project_type = :type, manager_id = :manager,
                    customer_id = :customer, project_source = :source,
                    planned_start_date = :plannedStart, planned_end_date = :plannedEnd,
                    project_goal = :goal, description = :description,
                    updated_by = :user, updated_at = now(), version = version + 1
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
        if ("ARCHIVED".equals(target)) {
            return jdbc.update("""
                    update project set project_status = :target, archived_at = now(), archived_by = :user,
                        archive_reason = :reason, updated_by = :user, updated_at = now(), version = version + 1
                    where id = :id and version = :version
                    """, params);
        }
        if ("COMPLETED".equals(target)) {
            return jdbc.update("""
                    update project set project_status = :target,
                        actual_end_date = coalesce(actual_end_date, current_date),
                        updated_by = :user, updated_at = now(), version = version + 1
                    where id = :id and version = :version
                    """, params);
        }
        return jdbc.update("""
                update project set project_status = :target, updated_by = :user,
                    updated_at = now(), version = version + 1
                where id = :id and version = :version
                """, params);
    }

    public boolean existsUser(long userId) {
        Long count = jdbc.getJdbcTemplate().queryForObject(
                "select count(*) from app_user where id = ? and status = 'ACTIVE'", Long.class, userId);
        return count != null && count > 0;
    }

    public boolean existsCounterparty(long counterpartyId) {
        Long count = jdbc.getJdbcTemplate().queryForObject(
                "select count(*) from counterparty where id = ?", Long.class, counterpartyId);
        return count != null && count > 0;
    }

    public void insertMember(long projectId, long userId, String role, long createdBy) {
        jdbc.update("insert into project_member(project_id, user_id, member_role, created_by) " +
                        "values (:project, :user, :role, :createdBy)",
                new MapSqlParameterSource()
                        .addValue("project", projectId)
                        .addValue("user", userId)
                        .addValue("role", role)
                        .addValue("createdBy", createdBy));
    }

    public int deleteMember(long projectId, long userId) {
        return jdbc.update("delete from project_member where project_id = :project and user_id = :user",
                new MapSqlParameterSource().addValue("project", projectId).addValue("user", userId));
    }

    public List<MemberRow> listMembers(long projectId) {
        return jdbc.query("""
                select m.user_id, u.username, u.display_name, m.member_role
                from project_member m join app_user u on u.id = m.user_id
                where m.project_id = :project
                order by m.created_at
                """, new MapSqlParameterSource("project", projectId),
                (rs, rowNum) -> new MemberRow(
                        rs.getLong("user_id"),
                        rs.getString("username"),
                        rs.getString("display_name"),
                        rs.getString("member_role")));
    }

    public void insertRelation(long projectId, long relatedProjectId, String type,
                               String description, long createdBy) {
        jdbc.update("insert into project_relation(project_id, related_project_id, relation_type, " +
                        "description, created_by) values (:project, :related, :type, :description, :createdBy)",
                new MapSqlParameterSource()
                        .addValue("project", projectId)
                        .addValue("related", relatedProjectId)
                        .addValue("type", type)
                        .addValue("description", description)
                        .addValue("createdBy", createdBy));
    }

    public List<ProjectContractRow> listContracts(long projectId) {
        return jdbc.query("""
                select c.id, c.contract_code, c.contract_name, c.contract_type,
                       c.contract_direction, c.contract_status, v.current_amount,
                       r.relation_type, r.allocated_amount, r.allocated_ratio,
                       r.allocation_method, r.description
                from project_contract_relation r
                join contract c on c.id = r.contract_id
                join v_contract_current_amount v on v.contract_id = c.id
                where r.project_id = :project
                order by r.created_at
                """, new MapSqlParameterSource("project", projectId),
                (rs, rowNum) -> new ProjectContractRow(
                        rs.getLong("id"),
                        rs.getString("contract_code"),
                        rs.getString("contract_name"),
                        rs.getString("contract_type"),
                        rs.getString("contract_direction"),
                        rs.getString("contract_status"),
                        rs.getBigDecimal("current_amount"),
                        rs.getString("relation_type"),
                        rs.getBigDecimal("allocated_amount"),
                        rs.getBigDecimal("allocated_ratio"),
                        rs.getString("allocation_method"),
                        rs.getString("description")));
    }

    public List<ProgressRow> listProgress(long projectId) {
        return jdbc.query("""
                select id, period, progress_percent, remark, created_by, created_at
                from project_progress where project_id = :project
                order by period desc
                """, new MapSqlParameterSource("project", projectId), progressMapper());
    }

    public Optional<ProgressRow> findProgress(long projectId, String period) {
        return jdbc.query("""
                select id, period, progress_percent, remark, created_by, created_at
                from project_progress where project_id = :project and period = :period
                """, new MapSqlParameterSource().addValue("project", projectId).addValue("period", period),
                progressMapper()).stream().findFirst();
    }

    public ProgressRow upsertProgress(long projectId, ProgressRequest request, long userId) {
        jdbc.update("""
                insert into project_progress(project_id, period, progress_percent, remark, created_by)
                values (:project, :period, :percent, :remark, :user)
                on conflict (project_id, period) do update
                set progress_percent = excluded.progress_percent,
                    remark = excluded.remark,
                    created_by = excluded.created_by,
                    created_at = now()
                """, new MapSqlParameterSource()
                .addValue("project", projectId)
                .addValue("period", request.period())
                .addValue("percent", request.progressPercent(), Types.NUMERIC)
                .addValue("remark", request.remark())
                .addValue("user", userId));
        return findProgress(projectId, request.period())
                .orElseThrow(() -> new IllegalStateException("progress vanished"));
    }

    public List<RelationRow> listRelations(long projectId) {
        return jdbc.query("""
                select r.id, r.related_project_id, p.project_code, p.project_name,
                       r.relation_type, r.description
                from project_relation r join project p on p.id = r.related_project_id
                where r.project_id = :project
                order by r.created_at
                """, new MapSqlParameterSource("project", projectId),
                (rs, rowNum) -> new RelationRow(
                        rs.getLong("id"),
                        rs.getLong("related_project_id"),
                        rs.getString("project_code"),
                        rs.getString("project_name"),
                        rs.getString("relation_type"),
                        rs.getString("description")));
    }

    private RowMapper<ProgressRow> progressMapper() {
        return (rs, rowNum) -> new ProgressRow(
                rs.getLong("id"),
                rs.getString("period"),
                rs.getBigDecimal("progress_percent"),
                rs.getString("remark"),
                nullableLong(rs, "created_by"),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private RowMapper<ProjectRow> mapper() {
        return (rs, rowNum) -> new ProjectRow(
                rs.getLong("id"),
                rs.getString("project_code"),
                rs.getString("project_name"),
                rs.getString("project_type"),
                rs.getString("project_status"),
                rs.getLong("department_id"),
                rs.getLong("manager_id"),
                nullableLong(rs, "customer_id"),
                rs.getString("project_source"),
                rs.getObject("planned_start_date", LocalDate.class),
                rs.getObject("planned_end_date", LocalDate.class),
                rs.getObject("actual_start_date", LocalDate.class),
                rs.getObject("actual_end_date", LocalDate.class),
                rs.getString("project_goal"),
                rs.getString("description"),
                rs.getObject("archived_at", OffsetDateTime.class),
                nullableLong(rs, "archived_by"),
                rs.getString("archive_reason"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("updated_at", OffsetDateTime.class),
                rs.getLong("version"));
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : ((Number) value).longValue();
    }
}
