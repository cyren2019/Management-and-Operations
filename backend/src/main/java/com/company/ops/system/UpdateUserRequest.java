package com.company.ops.system;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdateUserRequest(
        @NotBlank @Size(max = 100) String displayName,
        @Size(max = 32) String phone,
        @Email @Size(max = 128) String email,
        @NotBlank @Pattern(regexp = "ACTIVE|DISABLED") String status,
        @NotEmpty List<@NotBlank String> roleCodes) {
}
