package com.company.ops.system;

import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.ConflictException;
import com.company.ops.common.NotFoundException;
import com.company.ops.common.PageResult;
import com.company.ops.identity.CurrentUser;
import com.company.ops.identity.SessionAdmin;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class UserService {

    private static final String TEMP_ALPHABET =
            "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final int TEMP_LENGTH = 14;

    private final UserRepository repository;
    private final PasswordEncoder passwordEncoder;
    private final SessionAdmin sessionAdmin;
    private final AuditService auditService;
    private final SecureRandom random = new SecureRandom();

    public UserService(UserRepository repository, PasswordEncoder passwordEncoder,
                       SessionAdmin sessionAdmin, AuditService auditService) {
        this.repository = repository;
        this.passwordEncoder = passwordEncoder;
        this.sessionAdmin = sessionAdmin;
        this.auditService = auditService;
    }

    public PageResult<UserRow> search(String keyword, String status, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 200);
        return repository.search(keyword, status, safePage, safeSize);
    }

    public UserRow get(long id) {
        return requireUser(id);
    }

    public List<UserLookupRow> lookup(String keyword) {
        return repository.lookup(keyword);
    }

    @Transactional
    public UserRow create(CreateUserRequest request) {
        String username = request.username().trim();
        if (repository.existsUsername(username)) {
            throw new ConflictException("USERNAME_TAKEN", "username already exists");
        }
        List<Long> roleIds = requireRoles(request.roleCodes());
        String hash = passwordEncoder.encode(request.password());
        long id;
        try {
            id = repository.insert(username, request, hash);
        } catch (DuplicateKeyException ex) {
            throw new ConflictException("USERNAME_TAKEN", "username already exists");
        }
        repository.replaceRoles(id, roleIds);
        repository.insertPasswordHistory(id, hash);
        UserRow row = requireUser(id);
        auditService.record("CREATE", "USER", id, null, audit(row));
        return row;
    }

    @Transactional
    public UserRow update(long id, UpdateUserRequest request) {
        UserRow before = requireUser(id);
        List<Long> roleIds = requireRoles(request.roleCodes());
        Set<String> newRoles = Set.copyOf(request.roleCodes());
        boolean rolesChanged = !newRoles.equals(Set.copyOf(before.roles()));
        boolean statusChanged = !before.status().equals(request.status());
        boolean self = id == CurrentUser.id();

        if (self && statusChanged && "DISABLED".equals(request.status())) {
            throw new BusinessException("CANNOT_DISABLE_SELF", "you cannot disable your own account");
        }
        if (self && rolesChanged) {
            throw new BusinessException("CANNOT_CHANGE_OWN_ROLES",
                    "you cannot change your own role assignment");
        }

        int updated = repository.updateProfile(id, request, statusChanged || rolesChanged);
        if (updated == 0) {
            throw new NotFoundException("user not found");
        }
        if (rolesChanged) {
            repository.replaceRoles(id, roleIds);
        }
        if (statusChanged || rolesChanged) {
            sessionAdmin.expireSessionsOf(id);
        }
        UserRow after = requireUser(id);
        auditService.record("UPDATE", "USER", id, audit(before), audit(after));
        return after;
    }

    @Transactional
    public ResetPasswordResult resetPassword(long id, ResetPasswordRequest request) {
        requireUser(id);
        boolean generated = request.newPassword() == null || request.newPassword().isBlank();
        String plain = generated ? generatePassword() : request.newPassword();
        String hash = passwordEncoder.encode(plain);
        repository.resetPassword(id, hash);
        repository.insertPasswordHistory(id, hash);
        sessionAdmin.expireSessionsOf(id);
        auditService.record("RESET_PASSWORD", "USER", id, null,
                Map.of("userId", id, "temporaryPasswordGenerated", generated));
        return new ResetPasswordResult(id, generated ? plain : null, true);
    }

    @Transactional
    public int forceLogout(long id) {
        requireUser(id);
        repository.bumpAuthVersion(id);
        int expired = sessionAdmin.expireSessionsOf(id);
        auditService.record("FORCE_LOGOUT", "USER", id, null, Map.of("expiredSessions", expired));
        return expired;
    }

    public List<SessionAdmin.SessionView> sessions(long id) {
        requireUser(id);
        return sessionAdmin.sessionsOf(id);
    }

    private List<Long> requireRoles(List<String> codes) {
        List<Long> ids = repository.roleIdsFor(codes);
        if (ids == null) {
            throw new BusinessException("UNKNOWN_ROLE", "one or more role codes do not exist");
        }
        return ids;
    }

    private UserRow requireUser(long id) {
        return repository.find(id).orElseThrow(() -> new NotFoundException("user not found"));
    }

    private String generatePassword() {
        StringBuilder builder = new StringBuilder(TEMP_LENGTH);
        for (int i = 0; i < TEMP_LENGTH; i++) {
            builder.append(TEMP_ALPHABET.charAt(random.nextInt(TEMP_ALPHABET.length())));
        }
        return builder.toString();
    }

    private Map<String, Object> audit(UserRow row) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", row.id());
        map.put("username", row.username());
        map.put("display_name", row.displayName());
        map.put("status", row.status());
        map.put("roles", row.roles());
        return map;
    }
}
