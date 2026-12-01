package com.company.ops.scope;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Repository
public class ScopeRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ScopeRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Set<String> roles(long userId) {
        List<String> rows = jdbc.queryForList(
                "select r.code from role r join user_role ur on ur.role_id = r.id " +
                "where ur.user_id = :uid order by r.code",
                new MapSqlParameterSource("uid", userId),
                String.class);
        return new LinkedHashSet<>(rows);
    }

    public Set<Long> memberProjectIds(long userId) {
        return ids("""
                select id from project where manager_id = :uid
                union
                select project_id from project_member where user_id = :uid
                """, new MapSqlParameterSource("uid", userId));
    }

    public Set<Long> relatedProjectIds(long userId) {
        return ids("""
                with base as (
                    select id from project where manager_id = :uid
                    union
                    select project_id from project_member where user_id = :uid
                )
                select id from base
                union
                select related_project_id from project_relation
                 where project_id in (select id from base)
                union
                select project_id from project_relation
                 where related_project_id in (select id from base)
                union
                select a.project_id
                  from rd_deliverable_application a
                  join rd_deliverable d on d.id = a.deliverable_id
                 where d.project_id in (select id from base)
                union
                select pcr.project_id
                  from project_contract_relation pcr
                  join contract c on c.id = pcr.contract_id
                 where c.owner_id = :uid
                """, new MapSqlParameterSource("uid", userId));
    }

    public Set<Long> ownerContractIds(long userId) {
        return ids("select id from contract where owner_id = :uid",
                new MapSqlParameterSource("uid", userId));
    }

    public Set<Long> projectContractIds(Set<Long> projectIds) {
        if (projectIds.isEmpty()) {
            return Set.of();
        }
        return ids("select contract_id from project_contract_relation where project_id in (:ids)",
                new MapSqlParameterSource("ids", projectIds));
    }

    public Set<Long> rdProjectIds(long userId, boolean allRd) {
        if (allRd) {
            return ids("select id from project where project_type = 'RD'",
                    new MapSqlParameterSource());
        }
        return ids("""
                select p.id from project p
                 where p.project_type = 'RD'
                   and (p.manager_id = :uid
                        or exists (select 1 from project_member m
                                   where m.project_id = p.id and m.user_id = :uid))
                """, new MapSqlParameterSource("uid", userId));
    }

    public Set<Long> assetsUsedByProjects(Set<Long> projectIds) {
        if (projectIds.isEmpty()) {
            return Set.of();
        }
        return ids("select asset_id from asset_usage where project_id in (:ids)",
                new MapSqlParameterSource("ids", projectIds));
    }

    public Set<Long> assetsSourcedByContracts(Set<Long> contractIds) {
        if (contractIds.isEmpty()) {
            return Set.of();
        }
        return ids("select id from asset where source_contract_id in (:ids)",
                new MapSqlParameterSource("ids", contractIds));
    }

    private Set<Long> ids(String sql, MapSqlParameterSource params) {
        return new LinkedHashSet<>(jdbc.queryForList(sql, params, Long.class));
    }
}
