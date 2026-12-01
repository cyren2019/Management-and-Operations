package com.company.ops.relation;

public record GraphQuery(
        String keyword,
        String contractStatus,
        Long ownerId,
        Long contractId,
        boolean includeIsolated) {
}
