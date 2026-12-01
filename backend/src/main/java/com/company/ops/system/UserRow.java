package com.company.ops.system;

import java.time.OffsetDateTime;
import java.util.List;

public record UserRow(
        long id,
        String username,
        String displayName,
        String phone,
        String email,
        String status,
        boolean mustChangePassword,
        OffsetDateTime lockedUntil,
        OffsetDateTime lastLoginAt,
        OffsetDateTime createdAt,
        List<String> roles) {
}
