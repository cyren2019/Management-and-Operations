package com.company.ops.relation;

import com.company.ops.scope.ScopeContext;
import org.springframework.jdbc.core.RowMapper;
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

    public List<EdgeRow> edges(ScopeContext scope, GraphQuery query, int limit) {
        if (!hasContracts(scope)) {
            return List.of();
        }
        StringBuilder where = new StringBuilder(" where r.relation_type = 'OUTSOURCE_OF'");
        MapSqlParameterSource params = new MapSqlParameterSource();
        appendScope(where, params, scope);
        if (query.contractStatus() != null && !query.contractStatus().isBlank()) {
            where.append(" and (o.contract_status = :contractStatus or c.contract_status = :contractStatus)");
            params.addValue("contractStatus", query.contractStatus());
        }
        if (query.ownerId() != null) {
            where.append(" and (o.owner_id = :ownerId or c.owner_id = :ownerId)");
            params.addValue("ownerId", query.ownerId());
        }
        if (query.contractId() != null) {
            where.append(" and (o.id = :contractId or c.id = :contractId)");
            params.addValue("contractId", query.contractId());
        }
        if (query.keyword() != null && !query.keyword().isBlank()) {
            where.append(" and (o.contract_code ilike :keyword or o.contract_name ilike :keyword" +
                    " or c.contract_code ilike :keyword or c.contract_name ilike :keyword)");
            params.addValue("keyword", "%" + query.keyword().trim() + "%");
        }
        params.addValue("limit", limit + 1);
        return jdbc.query("""
                select r.id, r.relation_type, r.allocated_amount, r.allocated_ratio, r.description,
                       o.id as outsourcing_id, o.contract_code as outsourcing_code,
                       o.contract_name as outsourcing_name, o.contract_type as outsourcing_type,
                       o.contract_direction as outsourcing_direction,
                       o.contract_status as outsourcing_status,
                       vo.current_amount as outsourcing_amount,
                       c.id as contracting_id, c.contract_code as contracting_code,
                       c.contract_name as contracting_name, c.contract_type as contracting_type,
                       c.contract_direction as contracting_direction,
                       c.contract_status as contracting_status,
                       vc.current_amount as contracting_amount
                from contract_relation r
                join contract o on o.id = r.contract_id
                join contract c on c.id = r.related_contract_id
                join v_contract_current_amount vo on vo.contract_id = o.id
                join v_contract_current_amount vc on vc.contract_id = c.id
                """ + where + " order by c.contract_code, o.contract_code limit :limit",
                params, edgeMapper());
    }

    public List<ContractNodeRow> contracts(ScopeContext scope, GraphQuery query, int limit) {
        if (!hasContracts(scope)) {
            return List.of();
        }
        StringBuilder where = new StringBuilder(" where c.contract_type in ('SALES', 'OUTSOURCE')");
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (!scope.allContracts()) {
            where.append(" and c.id in (:ids)");
            params.addValue("ids", scope.contractIds());
        }
        if (query.contractStatus() != null && !query.contractStatus().isBlank()) {
            where.append(" and c.contract_status = :contractStatus");
            params.addValue("contractStatus", query.contractStatus());
        }
        if (query.ownerId() != null) {
            where.append(" and c.owner_id = :ownerId");
            params.addValue("ownerId", query.ownerId());
        }
        if (query.contractId() != null) {
            where.append(" and c.id = :contractId");
            params.addValue("contractId", query.contractId());
        }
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

    private boolean hasContracts(ScopeContext scope) {
        return scope.allContracts() || !scope.contractIds().isEmpty();
    }

    private void appendScope(StringBuilder where, MapSqlParameterSource params, ScopeContext scope) {
        if (!scope.allContracts()) {
            where.append(" and o.id in (:ids) and c.id in (:ids)");
            params.addValue("ids", scope.contractIds());
        }
    }

    private RowMapper<EdgeRow> edgeMapper() {
        return (rs, rowNum) -> new EdgeRow(
                rs.getLong("id"),
                rs.getLong("outsourcing_id"),
                rs.getString("outsourcing_code"),
                rs.getString("outsourcing_name"),
                rs.getString("outsourcing_type"),
                rs.getString("outsourcing_direction"),
                rs.getString("outsourcing_status"),
                rs.getBigDecimal("outsourcing_amount"),
                rs.getLong("contracting_id"),
                rs.getString("contracting_code"),
                rs.getString("contracting_name"),
                rs.getString("contracting_type"),
                rs.getString("contracting_direction"),
                rs.getString("contracting_status"),
                rs.getBigDecimal("contracting_amount"),
                rs.getString("relation_type"),
                rs.getBigDecimal("allocated_amount"),
                rs.getBigDecimal("allocated_ratio"),
                rs.getString("description"));
    }

    public record EdgeRow(long id,
                          long outsourcingId, String outsourcingCode, String outsourcingName,
                          String outsourcingType, String outsourcingDirection, String outsourcingStatus,
                          BigDecimal outsourcingAmount,
                          long contractingId, String contractingCode, String contractingName,
                          String contractingType, String contractingDirection, String contractingStatus,
                          BigDecimal contractingAmount,
                          String relationType, BigDecimal allocatedAmount, BigDecimal allocatedRatio,
                          String description) {
    }

    public record ContractNodeRow(long id, String code, String name, String type, String direction,
                                  String status, BigDecimal amount) {
    }
}
