package com.company.ops.system;

import com.company.ops.common.PageResult;
import com.company.ops.identity.SessionAdmin;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService service;

    public UserController(UserService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('system.user')")
    public PageResult<UserRow> list(@RequestParam(required = false) String keyword,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "20") int size) {
        return service.search(keyword, status, page, size);
    }

    @GetMapping("/lookup")
    public List<UserLookupRow> lookup(@RequestParam(required = false) String keyword) {
        return service.lookup(keyword);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('system.user')")
    public UserRow get(@PathVariable long id) {
        return service.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('system.user')")
    public ResponseEntity<UserRow> create(@Valid @RequestBody CreateUserRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('system.user')")
    public UserRow update(@PathVariable long id, @Valid @RequestBody UpdateUserRequest request) {
        return service.update(id, request);
    }

    @PostMapping("/{id}/reset-password")
    @PreAuthorize("hasAuthority('system.user')")
    public ResetPasswordResult resetPassword(@PathVariable long id,
                                             @Valid @RequestBody ResetPasswordRequest request) {
        return service.resetPassword(id, request);
    }

    @PostMapping("/{id}/force-logout")
    @PreAuthorize("hasAuthority('system.user')")
    public Map<String, Integer> forceLogout(@PathVariable long id) {
        return Map.of("expiredSessions", service.forceLogout(id));
    }

    @GetMapping("/{id}/sessions")
    @PreAuthorize("hasAuthority('system.user')")
    public List<SessionAdmin.SessionView> sessions(@PathVariable long id) {
        return service.sessions(id);
    }
}
