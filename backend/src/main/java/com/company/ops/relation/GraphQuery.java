package com.company.ops.relation;

public record GraphQuery(
        String keyword,
        String projectType,
        String projectStatus,
        String contractType,
        String contractDirection,
        String relationType,
        Long managerId,
        Long ownerId,
        Long projectId,
        Long contractId,
        boolean includeIsolated) {
}
