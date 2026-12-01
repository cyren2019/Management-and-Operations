package com.company.ops.system;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class RoleRepository {

    private final JdbcTemplate jdbc;

    public RoleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<RoleRow> findAll() {
        return jdbc.query("""
                select r.id, r.code, r.name, r.description,
                       coalesce((select array_agg(p.code order by p.code)
                                 from role_permission rp join permission p on p.id = rp.permission_id
                                 where rp.role_id = r.id), '{}') as permissions
                from role r order by r.id
                """, (rs, rowNum) -> new RoleRow(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("description"),
                permissions(rs)));
    }

    public Optional<RoleRow> find(long id) {
        return findAll().stream().filter(role -> role.id() == id).findFirst();
    }

    public List<PermissionRow> permissions() {
        return jdbc.query("""
                select id, code, name, type, module, sort_no from permission
                order by module, sort_no, code
                """, (rs, rowNum) -> new PermissionRow(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("type"),
                rs.getString("module"),
                rs.getInt("sort_no")));
    }

    public List<String> permissionCodes(long roleId) {
        return jdbc.queryForList("""
                select p.code from permission p join role_permission rp on rp.permission_id = p.id
                where rp.role_id = ? order by p.code
                """, String.class, roleId);
    }

    /** Returns permission ids for the codes, or null when any code is unknown. */
    public List<Long> permissionIdsFor(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, code from permission where code = any(string_to_array(?, ','))",
                String.join(",", codes));
        if (rows.size() != codes.stream().distinct().count()) {
            return null;
        }
        return rows.stream().map(row -> ((Number) row.get("id")).longValue()).toList();
    }

    public void replacePermissions(long roleId, List<Long> permissionIds) {
        jdbc.update("delete from role_permission where role_id = ?", roleId);
        for (Long permissionId : permissionIds) {
            jdbc.update("insert into role_permission(role_id, permission_id) values (?,?)",
                    roleId, permissionId);
        }
    }

    public List<Long> userIdsWithRole(long roleId) {
        return jdbc.queryForList("select user_id from user_role where role_id = ?",
                Long.class, roleId);
    }

    private List<String> permissions(java.sql.ResultSet rs) throws java.sql.SQLException {
        java.sql.Array array = rs.getArray("permissions");
        if (array == null) {
            return List.of();
        }
        return List.of((String[]) array.getArray());
    }
}
