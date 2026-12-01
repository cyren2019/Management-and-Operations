package com.company.ops.scope;

import org.springframework.stereotype.Component;

/**
 * Write-path guard. Read paths use the same ScopeContext; this class is the
 * one place that decides whether a target project/contract/asset may be
 * mutated by the current scope.
 */
@Component
public class ScopeGuard {

    public void assertWritable(ScopeContext scope, Long projectId, Long contractId, Long assetId) {
        if (projectId != null && !scope.canWriteProject(projectId)) {
            throw new ScopeAccessDeniedException("project " + projectId + " is outside scope " + scope.module());
        }
        if (contractId != null && !scope.canWriteContract(contractId)) {
            throw new ScopeAccessDeniedException("contract " + contractId + " is outside scope " + scope.module());
        }
        if (assetId != null && !scope.canWriteAsset(assetId)) {
            throw new ScopeAccessDeniedException("asset " + assetId + " is outside scope " + scope.module());
        }
    }
}
