package com.company.ops.identity;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class DbUserDetailsService implements UserDetailsService {

    private final JdbcTemplate jdbc;

    public DbUserDetailsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "select id, username, password_hash, display_name, status, must_change_password, locked_until " +
                "from app_user where username = ?", username);
        if (rows.isEmpty()) {
            throw new UsernameNotFoundException("user not found");
        }
        Map<String, Object> row = rows.get(0);
        long userId = ((Number) row.get("id")).longValue();
        String status = (String) row.get("status");
        Object lockedValue = row.get("locked_until");
        java.time.Instant lockedUntil = null;
        if (lockedValue instanceof Timestamp timestamp) {
            lockedUntil = timestamp.toInstant();
        } else if (lockedValue instanceof java.time.OffsetDateTime offsetDateTime) {
            lockedUntil = offsetDateTime.toInstant();
        }
        boolean locked = lockedUntil != null && lockedUntil.isAfter(java.time.Instant.now());

        Set<String> roles = new LinkedHashSet<>(jdbc.queryForList(
                "select r.code from role r join user_role ur on ur.role_id = r.id where ur.user_id = ?",
                String.class, userId));
        Set<String> permissions = new LinkedHashSet<>(jdbc.queryForList(
                "select distinct p.code from permission p " +
                "join role_permission rp on rp.permission_id = p.id " +
                "join user_role ur on ur.role_id = rp.role_id where ur.user_id = ?",
                String.class, userId));

        return new UserPrincipal(
                userId,
                (String) row.get("username"),
                (String) row.get("display_name"),
                (String) row.get("password_hash"),
                Boolean.TRUE.equals(row.get("must_change_password")),
                !"DISABLED".equals(status),
                !locked,
                roles,
                permissions);
    }
}
