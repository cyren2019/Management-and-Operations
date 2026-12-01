package com.company.ops.system;

import com.company.ops.common.PageResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class UserRepository {

    private static final String USER_COLUMNS = """
            select u.id, u.username, u.display_name, u.phone, u.email, u.status,
                   u.must_change_password, u.locked_until, u.last_login_at, u.created_at,
                   coalesce((select array_agg(r.code order by r.code)
                             from user_role ur join role r on r.id = ur.role_id
                             where ur.user_id = u.id), '{}') as roles
            from app_user u
            """;

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PageResult<UserRow> search(String keyword, String status, int page, int size) {
        StringBuilder where = new StringBuilder(" where 1 = 1");
        List<Object> args = new java.util.ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            where.append(" and (u.username ilike ? or u.display_name ilike ?)");
            args.add("%" + keyword.trim() + "%");
            args.add("%" + keyword.trim() + "%");
        }
        if (status != null && !status.isBlank()) {
            where.append(" and u.status = ?");
            args.add(status);
        }
        Long total = jdbc.queryForObject("select count(*) from app_user u" + where,
                Long.class, args.toArray());
        args.add(size);
        args.add((page - 1) * size);
        List<UserRow> items = jdbc.query(USER_COLUMNS + where +
                " order by u.created_at desc limit ? offset ?", mapper(), args.toArray());
        return new PageResult<>(items, total == null ? 0 : total, page, size);
    }

    public Optional<UserRow> find(long id) {
        List<UserRow> rows = jdbc.query(USER_COLUMNS + " where u.id = ?", mapper(), id);
        return rows.stream().findFirst();
    }

    public List<UserLookupRow> lookup(String keyword) {
        StringBuilder sql = new StringBuilder(
                "select id, username, display_name from app_user where status = 'ACTIVE'");
        List<Object> args = new java.util.ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" and (username ilike ? or display_name ilike ?)");
            args.add("%" + keyword.trim() + "%");
            args.add("%" + keyword.trim() + "%");
        }
        sql.append(" order by display_name, username limit 50");
        return jdbc.query(sql.toString(),
                (rs, rowNum) -> new UserLookupRow(
                        rs.getLong("id"), rs.getString("username"), rs.getString("display_name")),
                args.toArray());
    }

    public boolean existsUsername(String username) {
        Long count = jdbc.queryForObject(
                "select count(*) from app_user where username = ?", Long.class, username);
        return count != null && count > 0;
    }

    public boolean exists(long id) {
        Long count = jdbc.queryForObject("select count(*) from app_user where id = ?", Long.class, id);
        return count != null && count > 0;
    }

    public long insert(String username, CreateUserRequest request, String passwordHash) {
        return jdbc.queryForObject("""
                insert into app_user(username, password_hash, display_name, phone, email,
                    status, must_change_password, password_updated_at)
                values (?,?,?,?,?, 'ACTIVE', ?, now())
                returning id
                """, Long.class,
                username,
                passwordHash,
                request.displayName(),
                request.phone(),
                request.email(),
                request.mustChangePassword() == null || request.mustChangePassword());
    }

    public int updateProfile(long id, UpdateUserRequest request, boolean bumpAuthVersion) {
        return jdbc.update("""
                update app_user set display_name = ?, phone = ?, email = ?, status = ?,
                    auth_version = auth_version + ?, updated_at = now()
                where id = ?
                """, request.displayName(), request.phone(), request.email(), request.status(),
                bumpAuthVersion ? 1 : 0, id);
    }

    public void resetPassword(long id, String passwordHash) {
        jdbc.update("""
                update app_user set password_hash = ?, must_change_password = true,
                    password_updated_at = now(), auth_version = auth_version + 1,
                    failed_login_count = 0, locked_until = null, updated_at = now()
                where id = ?
                """, passwordHash, id);
    }

    public void bumpAuthVersion(long id) {
        jdbc.update("update app_user set auth_version = auth_version + 1, updated_at = now() where id = ?",
                id);
    }

    public void insertPasswordHistory(long userId, String passwordHash) {
        jdbc.update("insert into password_history(user_id, password_hash) values (?,?)",
                userId, passwordHash);
    }

    public List<String> roleCodes(long userId) {
        return jdbc.queryForList("""
                select r.code from role r join user_role ur on ur.role_id = r.id
                where ur.user_id = ? order by r.code
                """, String.class, userId);
    }

    /** Returns the role ids for the codes, or null when any code is unknown. */
    public List<Long> roleIdsFor(Collection<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, code from role where code = any(string_to_array(?, ','))",
                String.join(",", codes));
        if (rows.size() != codes.stream().distinct().count()) {
            return null;
        }
        return rows.stream().map(row -> ((Number) row.get("id")).longValue()).toList();
    }

    public void replaceRoles(long userId, Collection<Long> roleIds) {
        jdbc.update("delete from user_role where user_id = ?", userId);
        for (Long roleId : roleIds) {
            jdbc.update("insert into user_role(user_id, role_id) values (?,?)", userId, roleId);
        }
    }

    private RowMapper<UserRow> mapper() {
        return (rs, rowNum) -> new UserRow(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("phone"),
                rs.getString("email"),
                rs.getString("status"),
                rs.getBoolean("must_change_password"),
                rs.getObject("locked_until", OffsetDateTime.class),
                rs.getObject("last_login_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class),
                roles(rs));
    }

    private List<String> roles(ResultSet rs) throws SQLException {
        java.sql.Array array = rs.getArray("roles");
        if (array == null) {
            return List.of();
        }
        return List.of((String[]) array.getArray());
    }
}
