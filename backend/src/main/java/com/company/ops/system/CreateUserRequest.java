package com.company.ops.system;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateUserRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{3,64}",
                message = "must be 3-64 characters of letters, digits, dot, underscore or hyphen")
        String username,
        @NotBlank @Size(min = 10, max = 100) String password,
        @NotBlank @Size(max = 100) String displayName,
        @Size(max = 32) String phone,
        @Email @Size(max = 128) String email,
        @NotEmpty List<@NotBlank String> roleCodes,
        Boolean mustChangePassword) {
}
