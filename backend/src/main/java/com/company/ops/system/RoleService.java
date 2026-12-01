package com.company.ops.system;

import com.company.ops.common.AuditService;
import com.company.ops.common.BusinessException;
import com.company.ops.common.NotFoundException;
import com.company.ops.identity.SessionAdmin;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class RoleService {

    /** The system administrator role is seeded and must stay fully privileged. */
    private static final String IMMUTABLE_ROLE = "OPS_ADMIN";

    private final RoleRepository repository;
    private final SessionAdmin sessionAdmin;
    private final AuditService auditService;

    public RoleService(RoleRepository repository, SessionAdmin sessionAdmin,
                       AuditService auditService) {
        this.repository = repository;
        this.sessionAdmin = sessionAdmin;
        this.auditService = auditService;
    }

    public List<RoleRow> list() {
        return repository.findAll();
    }

    public List<PermissionRow> permissions() {
        return repository.permissions();
    }

    @Transactional
    public RoleRow updatePermissions(long roleId, RolePermissionRequest request) {
        RoleRow before = repository.find(roleId)
                .orElseThrow(() -> new NotFoundException("role not found"));
        if (IMMUTABLE_ROLE.equals(before.code())) {
            throw new BusinessException("ROLE_IMMUTABLE", "the OPS_ADMIN role cannot be modified");
        }
        List<Long> permissionIds = repository.permissionIdsFor(request.codes());
        if (permissionIds == null) {
            throw new BusinessException("UNKNOWN_PERMISSION", "one or more permission codes do not exist");
        }
        List<String> beforeCodes = repository.permissionCodes(roleId);
        repository.replacePermissions(roleId, permissionIds);
        RoleRow after = repository.find(roleId).orElseThrow(() -> new NotFoundException("role not found"));

        // Permissions are loaded at login; existing sessions must re-authenticate.
        sessionAdmin.expireSessionsOfUsers(repository.userIdsWithRole(roleId));

        Map<String, Object> beforeData = new LinkedHashMap<>();
        beforeData.put("permissions", beforeCodes);
        Map<String, Object> afterData = new LinkedHashMap<>();
        afterData.put("permissions", after.permissions());
        auditService.record("UPDATE_PERMISSIONS", "ROLE", roleId, beforeData, afterData);
        return after;
    }
}
