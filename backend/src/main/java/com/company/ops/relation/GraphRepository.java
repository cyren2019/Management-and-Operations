package com.company.ops.relation;

import com.company.ops.scope.ScopeContext;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public class GraphRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public GraphRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<EdgeRow> edges(ScopeContext projectScope, ScopeContext contractScope,
                               GraphQuery query, int limit) {
        if (!hasProjects(projectScope) || !hasContracts(contractScope)) {
            return List.of();
        }
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        appendProjectScope(where, params, projectScope);
        appendContractScope(where, params, contractScope);
        appendProjectFilters(where, params, query);
        appendContractFilters(where, params, query);
        if (query.relationType() != null && !query.relationType().isBlank()) {
            where.append(" and r.relation_type = :relationType");
            params.addValue("relationType", query.relationType());
        }
        if (query.keyword() != null && !query.keyword().isBlank()) {
            where.append(" and (p.project_code ilike :keyword or p.project_name ilike :keyword" +
                    " or c.contract_code ilike :keyword or c.contract_name ilike :keyword)");
            params.addValue("keyword", "%" + query.keyword().trim() + "%");
        }
        params.addValue("limit", limit + 1);
        return jdbc.query("""
                select r.id, r.project_id, r.contract_id, r.relation_type,
                       r.allocated_amount, r.allocated_ratio,
                       p.project_code, p.project_name, p.project_type, p.project_status,
                       c.contract_code, c.contract_name, c.contract_type, c.contract_direction,
                       c.contract_status, v.current_amount
                from project_contract_relation r
                join project p on p.id = r.project_id
                join contract c on c.id = r.contract_id
                join v_contract_current_amount v on v.contract_id = c.id
                """ + where + " order by c.contract_code, p.project_code limit :limit",
                params, (rs, rowNum) -> new EdgeRow(
                        rs.getLong("id"),
                        rs.getLong("project_id"),
                        rs.getLong("contract_id"),
                        rs.getString("relation_type"),
                        rs.getBigDecimal("allocated_amount"),
                        rs.getBigDecimal("allocated_ratio"),
                        rs.getString("project_code"),
                        rs.getString("project_name"),
                        rs.getString("project_type"),
                        rs.getString("project_status"),
                        rs.getString("contract_code"),
                        rs.getString("contract_name"),
                        rs.getString("contract_type"),
                        rs.getString("contract_direction"),
                        rs.getString("contract_status"),
                        rs.getBigDecimal("current_amount")));
    }

    public List<ProjectNodeRow> projects(ScopeContext scope, GraphQuery query, int limit) {
        if (!hasProjects(scope)) {
            return List.of();
        }
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        appendProjectScope(where, params, scope);
        appendProjectFilters(where, params, query);
        if (query.keyword() != null && !query.keyword().isBlank()) {
            where.append(" and (p.project_code ilike :keyword or p.project_name ilike :keyword)");
            params.addValue("keyword", "%" + query.keyword().trim() + "%");
        }
        params.addValue("limit", limit + 1);
        return jdbc.query("select p.id, p.project_code, p.project_name, p.project_type, p.project_status " +
                        "from project p" + where + " order by p.project_code limit :limit",
                params, (rs, rowNum) -> new ProjectNodeRow(
                        rs.getLong("id"),
                        rs.getString("project_code"),
                        rs.getString("project_name"),
                        rs.getString("project_type"),
                        rs.getString("project_status")));
    }

    public List<ContractNodeRow> contracts(ScopeContext scope, GraphQuery query, int limit) {
        if (!hasContracts(scope)) {
            return List.of();
        }
        StringBuilder where = new StringBuilder(" where 1 = 1");
        MapSqlParameterSource params = new MapSqlParameterSource();
        appendContractScope(where, params, scope);
        appendContractFilters(where, params, query);
        if (query.keyword() != null && !query.keyword().isBlank()) {
            where.append(" and (c.contract_code ilike :keyword or c.contract_name ilike :keyword)");
            params.addValue("keyword", "%" + query.keyword().trim() + "%");
        }
        params.addValue("limit", limit + 1);
        return jdbc.query("""
                select c.id, c.contract_code, c.contract_name, c.contract_type, c.contract_direction,
                       c.contract_status, v.current_amount
                from contract c join v_contract_current_amount v on v.contract_id = c.id
                """ + where + " order by c.contract_code limit :limit",
                params, (rs, rowNum) -> new ContractNodeRow(
                        rs.getLong("id"),
                        rs.getString("contract_code"),
                        rs.getString("contract_name"),
                        rs.getString("contract_type"),
                        rs.getString("contract_direction"),
                        rs.getString("contract_status"),
                        rs.getBigDecimal("current_amount")));
    }

    private boolean hasProjects(ScopeContext scope) {
        return scope.allProjects() || !scope.projectIds().isEmpty();
    }

    private boolean hasContracts(ScopeContext scope) {
        return scope.allContracts() || !scope.contractIds().isEmpty();
    }

    private void appendProjectScope(StringBuilder where, MapSqlParameterSource params, ScopeContext scope) {
        if (!scope.allProjects()) {
            where.append(" and p.id in (:projectIds)");
            params.addValue("projectIds", scope.projectIds());
        }
    }

    private void appendContractScope(StringBuilder where, MapSqlParameterSource params, ScopeContext scope) {
        if (!scope.allContracts()) {
            where.append(" and c.id in (:contractIds)");
            params.addValue("contractIds", scope.contractIds());
        }
    }

    private void appendProjectFilters(StringBuilder where, MapSqlParameterSource params, GraphQuery query) {
        if (query.projectType() != null && !query.projectType().isBlank()) {
            where.append(" and p.project_type = :projectType");
            params.addValue("projectType", query.projectType());
        }
        if (query.projectStatus() != null && !query.projectStatus().isBlank()) {
            where.append(" and p.project_status = :projectStatus");
            params.addValue("projectStatus", query.projectStatus());
        }
        if (query.managerId() != null) {
            where.append(" and p.manager_id = :managerId");
            params.addValue("managerId", query.managerId());
        }
        if (query.projectId() != null) {
            where.append(" and p.id = :projectId");
            params.addValue("projectId", query.projectId());
        }
        if (query.contractId() != null) {
            where.append(" and exists (select 1 from project_contract_relation fr" +
                    " where fr.project_id = p.id and fr.contract_id = :contractId)");
            params.addValue("contractId", query.contractId());
        }
    }

    private void appendContractFilters(StringBuilder where, MapSqlParameterSource params, GraphQuery query) {
        if (query.contractType() != null && !query.contractType().isBlank()) {
            where.append(" and c.contract_type = :contractType");
            params.addValue("contractType", query.contractType());
        }
        if (query.contractDirection() != null && !query.contractDirection().isBlank()) {
            where.append(" and c.contract_direction = :contractDirection");
            params.addValue("contractDirection", query.contractDirection());
        }
        if (query.ownerId() != null) {
            where.append(" and c.owner_id = :ownerId");
            params.addValue("ownerId", query.ownerId());
        }
        if (query.contractId() != null) {
            where.append(" and c.id = :contractId");
            params.addValue("contractId", query.contractId());
        }
        if (query.projectId() != null) {
            where.append(" and exists (select 1 from project_contract_relation fr" +
                    " where fr.contract_id = c.id and fr.project_id = :projectId)");
            params.addValue("projectId", query.projectId());
        }
    }

    public record EdgeRow(long id, long projectId, long contractId, String relationType,
                          BigDecimal allocatedAmount, BigDecimal allocatedRatio,
                          String projectCode, String projectName, String projectType, String projectStatus,
                          String contractCode, String contractName, String contractType,
                          String contractDirection, String contractStatus, BigDecimal contractAmount) {
    }

    public record ProjectNodeRow(long id, String code, String name, String type, String status) {
    }

    public record ContractNodeRow(long id, String code, String name, String type, String direction,
                                  String status, BigDecimal amount) {
    }
}
