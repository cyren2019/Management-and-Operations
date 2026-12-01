package com.company.ops.identity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * First-run bootstrap: creates one OPS_ADMIN user only when the table is empty.
 * Password comes from OPS_BOOTSTRAP_ADMIN_PASSWORD; first login must change it.
 */
@Component
@ConditionalOnProperty(name = "ops.bootstrap-admin.enabled", havingValue = "true")
public class BootstrapAdminRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminRunner.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;
    private final String displayName;

    public BootstrapAdminRunner(JdbcTemplate jdbc,
                                PasswordEncoder passwordEncoder,
                                @Value("${ops.bootstrap-admin.username:admin}") String username,
                                @Value("${ops.bootstrap-admin.password:}") String password,
                                @Value("${ops.bootstrap-admin.display-name:系统管理员}") String displayName) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.username = username;
        this.password = password;
        this.displayName = displayName;
    }

    @Override
    public void run(ApplicationArguments args) {
        Long count = jdbc.queryForObject("select count(*) from app_user", Long.class);
        if (count != null && count > 0) {
            return;
        }
        if (password == null || password.isBlank()) {
            log.warn("no users exist and OPS_BOOTSTRAP_ADMIN_PASSWORD is empty; bootstrap skipped");
            return;
        }
        long userId = jdbc.queryForObject(
                "insert into app_user(username, password_hash, display_name, must_change_password) " +
                "values (?,?,?,true) returning id",
                Long.class, username, passwordEncoder.encode(password), displayName);
        Long roleId = jdbc.queryForObject("select id from role where code = 'OPS_ADMIN'", Long.class);
        jdbc.update("insert into user_role(user_id, role_id) values (?,?)", userId, roleId);
        log.info("bootstrap admin '{}' created; first login must change the password", username);
    }
}
