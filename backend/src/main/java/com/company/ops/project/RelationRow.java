package com.company.ops.project;

public record RelationRow(
        long id,
        long relatedProjectId,
        String relatedProjectCode,
        String relatedProjectName,
        String relationType,
        String description) {
}
