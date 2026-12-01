package com.company.ops.system;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class RoleController {

    private final RoleService service;

    public RoleController(RoleService service) {
        this.service = service;
    }

    @GetMapping("/api/roles")
    @PreAuthorize("hasAuthority('system.user')")
    public List<RoleRow> roles() {
        return service.list();
    }

    @PutMapping("/api/roles/{id}/permissions")
    @PreAuthorize("hasAuthority('system.user')")
    public RoleRow updatePermissions(@PathVariable long id,
                                     @Valid @RequestBody RolePermissionRequest request) {
        return service.updatePermissions(id, request);
    }

    @GetMapping("/api/permissions")
    @PreAuthorize("hasAuthority('system.user')")
    public List<PermissionRow> permissions() {
        return service.permissions();
    }
}
