package com.company.ops.scope;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Role x module -> scope code. A user with several roles gets the union of
 * their module scopes; any ALL wins.
 */
@Component
public class ScopePolicy {

    private static final Map<String, Map<Module, ScopeCode>> ROLE_SCOPES = Map.of(
            "DEPT_HEAD", all(ScopeCode.ALL),
            "OPS_ADMIN", all(ScopeCode.ALL),
            "FINANCE", Map.of(
                    Module.DASHBOARD, ScopeCode.ALL,
                    Module.PROJECT, ScopeCode.ALL,
                    Module.CONTRACT, ScopeCode.ALL,
                    Module.COST, ScopeCode.ALL,
                    Module.FUND, ScopeCode.ALL,
                    Module.RD, ScopeCode.ALL,
                    Module.ASSET, ScopeCode.ALL,
                    Module.REPORT, ScopeCode.ALL,
                    Module.SYSTEM, ScopeCode.NONE),
            "BUSINESS", Map.of(
                    Module.DASHBOARD, ScopeCode.RELATED_PROJECTS,
                    Module.PROJECT, ScopeCode.ALL,
                    Module.CONTRACT, ScopeCode.ALL,
                    Module.COST, ScopeCode.ALL,
                    Module.FUND, ScopeCode.OWNER_OR_PROJECT_CONTRACTS,
                    Module.RD, ScopeCode.NONE,
                    Module.ASSET, ScopeCode.SOURCED_ASSETS,
                    Module.REPORT, ScopeCode.NONE,
                    Module.SYSTEM, ScopeCode.NONE),
            "PROJECT_MANAGER", Map.of(
                    Module.DASHBOARD, ScopeCode.RELATED_PROJECTS,
                    Module.PROJECT, ScopeCode.MEMBER_PROJECTS,
                    Module.CONTRACT, ScopeCode.OWNER_OR_PROJECT_CONTRACTS,
                    Module.COST, ScopeCode.MEMBER_PROJECTS,
                    Module.FUND, ScopeCode.MEMBER_PROJECTS,
                    Module.RD, ScopeCode.RELATED_PROJECTS,
                    Module.ASSET, ScopeCode.USED_ASSETS,
                    Module.REPORT, ScopeCode.NONE,
                    Module.SYSTEM, ScopeCode.NONE),
            "RD", Map.of(
                    Module.DASHBOARD, ScopeCode.RELATED_PROJECTS,
                    Module.PROJECT, ScopeCode.RELATED_PROJECTS,
                    Module.CONTRACT, ScopeCode.PROJECT_CONTRACTS,
                    Module.COST, ScopeCode.RD_COSTS,
                    Module.FUND, ScopeCode.NONE,
                    Module.RD, ScopeCode.ALL,
                    Module.ASSET, ScopeCode.USED_ASSETS,
                    Module.REPORT, ScopeCode.NONE,
                    Module.SYSTEM, ScopeCode.NONE)
    );

    public Set<ScopeCode> resolve(Collection<String> roles, Module module) {
        if (roles == null || roles.isEmpty()) {
            return Set.of(ScopeCode.NONE);
        }
        EnumSet<ScopeCode> result = EnumSet.noneOf(ScopeCode.class);
        for (String role : roles) {
            Map<Module, ScopeCode> byModule = ROLE_SCOPES.get(role);
            if (byModule != null) {
                result.add(byModule.getOrDefault(module, ScopeCode.NONE));
            }
        }
        if (result.isEmpty()) {
            return Set.of(ScopeCode.NONE);
        }
        if (result.contains(ScopeCode.ALL)) {
            return Set.of(ScopeCode.ALL);
        }
        return Collections.unmodifiableSet(result);
    }

    private static Map<Module, ScopeCode> all(ScopeCode code) {
        EnumMap<Module, ScopeCode> map = new EnumMap<>(Module.class);
        for (Module module : Module.values()) {
            map.put(module, code);
        }
        return Collections.unmodifiableMap(map);
    }
}
