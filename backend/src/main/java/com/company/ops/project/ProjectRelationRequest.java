package com.company.ops.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ProjectRelationRequest(
        @NotNull Long relatedProjectId,
        @NotBlank String relationType,
        String description) {
}
