package com.company.ops.identity;

import com.company.ops.common.BusinessException;
import com.company.ops.security.LoginRateLimiter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final LoginRateLimiter rateLimiter;
    private final SessionAdmin sessionAdmin;

    public AuthController(AuthenticationManager authenticationManager,
                          SecurityContextRepository securityContextRepository,
                          JdbcTemplate jdbc,
                          PasswordEncoder passwordEncoder,
                          LoginRateLimiter rateLimiter,
                          SessionAdmin sessionAdmin) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.rateLimiter = rateLimiter;
        this.sessionAdmin = sessionAdmin;
    }

    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request,
                                   HttpServletRequest servletRequest,
                                   HttpServletResponse servletResponse) {
        String ip = servletRequest.getRemoteAddr();
        rateLimiter.assertAllowed(request.username(), ip);
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.username(), request.password()));
            UserPrincipal principal = (UserPrincipal) authentication.getPrincipal();

            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            securityContextRepository.saveContext(context, servletRequest, servletResponse);
            sessionAdmin.register(servletRequest, principal);

            rateLimiter.onSuccess(request.username(), ip);
            jdbc.update("update app_user set failed_login_count = 0, locked_until = null, " +
                    "last_login_at = now() where id = ?", principal.userId());
            return ResponseEntity.ok(me(principal));
        } catch (BadCredentialsException ex) {
            rateLimiter.onFailure(request.username(), ip);
            jdbc.update("update app_user set failed_login_count = failed_login_count + 1 " +
                    "where username = ?", request.username());
            throw ex;
        }
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return me(CurrentUser.principal());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                               HttpServletRequest servletRequest) {
        UserPrincipal principal = CurrentUser.principal();
        Map<String, Object> row = jdbc.queryForMap(
                "select password_hash from app_user where id = ?", principal.userId());
        if (!passwordEncoder.matches(request.oldPassword(), (String) row.get("password_hash"))) {
            throw new BusinessException("INVALID_OLD_PASSWORD", "old password is incorrect");
        }
        String encoded = passwordEncoder.encode(request.newPassword());
        jdbc.update("update app_user set password_hash = ?, must_change_password = false, " +
                        "password_updated_at = now(), auth_version = auth_version + 1 where id = ?",
                encoded, principal.userId());
        jdbc.update("insert into password_history(user_id, password_hash) values (?,?)",
                principal.userId(), encoded);
        var session = servletRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    private Map<String, Object> me(UserPrincipal principal) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", principal.userId());
        result.put("username", principal.username());
        result.put("displayName", principal.displayName());
        result.put("roles", principal.roles());
        result.put("permissions", principal.permissions());
        result.put("mustChangePassword", principal.mustChangePassword());
        return result;
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record ChangePasswordRequest(@NotBlank String oldPassword,
                                        @NotBlank @Size(min = 10, max = 100) String newPassword) {
    }
}
