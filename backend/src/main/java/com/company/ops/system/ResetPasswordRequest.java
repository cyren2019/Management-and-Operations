package com.company.ops.system;

import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(@Size(min = 10, max = 100) String newPassword) {
}
