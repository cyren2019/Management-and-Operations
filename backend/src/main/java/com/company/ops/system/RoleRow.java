package com.company.ops.system;

import java.util.List;

public record RoleRow(long id, String code, String name, String description, List<String> permissions) {
}
