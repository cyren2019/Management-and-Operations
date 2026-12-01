package com.company.ops.scope;

import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;

@Component
public class ScopeResolver {

    private final ScopeRepository repository;
    private final ScopePolicy policy;

    public ScopeResolver(ScopeRepository repository, ScopePolicy policy) {
        this.repository = repository;
        this.policy = policy;
    }

    public ScopeContext resolve(long userId, Module module) {
        Set<String> roles = repository.roles(userId);
        Set<ScopeCode> codes = policy.resolve(roles, module);
        if (codes.contains(ScopeCode.ALL)) {
            return ScopeContext.all(userId, module, codes);
        }

        Set<Long> projects = new LinkedHashSet<>();
        Set<Long> contracts = new LinkedHashSet<>();
        Set<Long> assets = new LinkedHashSet<>();
        boolean rdRole = roles.contains("RD");

        for (ScopeCode code : codes) {
            switch (code) {
                case MEMBER_PROJECTS -> projects.addAll(repository.memberProjectIds(userId));
                case RELATED_PROJECTS -> projects.addAll(repository.relatedProjectIds(userId));
                case PROJECT_CONTRACTS -> contracts.addAll(
                        repository.projectContractIds(repository.relatedProjectIds(userId)));
                case OWNER_CONTRACTS -> contracts.addAll(repository.ownerContractIds(userId));
                case OWNER_OR_PROJECT_CONTRACTS -> {
                    contracts.addAll(repository.ownerContractIds(userId));
                    contracts.addAll(repository.projectContractIds(repository.relatedProjectIds(userId)));
                }
                case RD_COSTS -> projects.addAll(repository.rdProjectIds(userId, rdRole));
                case USED_ASSETS -> assets.addAll(
                        repository.assetsUsedByProjects(repository.relatedProjectIds(userId)));
                case SOURCED_ASSETS -> assets.addAll(
                        repository.assetsSourcedByContracts(repository.ownerContractIds(userId)));
                case ALL, NONE -> {
                    // ALL is returned above; NONE contributes nothing.
                }
            }
        }

        return new ScopeContext(userId, module, codes, false, false, false,
                projects, contracts, assets);
    }
}
