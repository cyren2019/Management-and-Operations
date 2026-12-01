package com.company.ops.scope;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Resolved data scope for one user in one module. The same object is used by
 * read paths, write-path guards and metric cache fingerprints.
 */
public record ScopeContext(
        long userId,
        Module module,
        Set<ScopeCode> codes,
        boolean allProjects,
        boolean allContracts,
        boolean allAssets,
        Set<Long> projectIds,
        Set<Long> contractIds,
        Set<Long> assetIds) {

    public ScopeContext {
        codes = codes == null ? Set.of() : Set.copyOf(codes);
        projectIds = projectIds == null ? Set.of() : Set.copyOf(projectIds);
        contractIds = contractIds == null ? Set.of() : Set.copyOf(contractIds);
        assetIds = assetIds == null ? Set.of() : Set.copyOf(assetIds);
    }

    public static ScopeContext all(long userId, Module module, Set<ScopeCode> codes) {
        return new ScopeContext(userId, module, codes, true, true, true, Set.of(), Set.of(), Set.of());
    }

    public boolean canWriteProject(long projectId) {
        return allProjects || projectIds.contains(projectId);
    }

    public boolean canWriteContract(long contractId) {
        return allContracts || contractIds.contains(contractId);
    }

    public boolean canWriteAsset(long assetId) {
        return allAssets || assetIds.contains(assetId);
    }

    /** Stable cache fingerprint: module + codes + sorted ids. */
    public String fingerprint() {
        return module.name() + "|" + codes.stream().map(Enum::name).sorted().collect(Collectors.joining(","))
                + "|" + allProjects + allContracts + allAssets
                + "|" + sorted(projectIds) + "|" + sorted(contractIds) + "|" + sorted(assetIds);
    }

    private static String sorted(Set<Long> ids) {
        return ids.stream().sorted().map(String::valueOf).collect(Collectors.joining(","));
    }
}
