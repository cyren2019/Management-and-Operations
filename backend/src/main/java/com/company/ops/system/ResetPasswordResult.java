package com.company.ops.system;

public record ResetPasswordResult(long userId, String temporaryPassword, boolean mustChangePassword) {
}
