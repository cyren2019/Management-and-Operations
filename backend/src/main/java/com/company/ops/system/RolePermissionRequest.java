package com.company.ops.system;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record RolePermissionRequest(@NotNull List<@NotBlank String> codes) {
}
