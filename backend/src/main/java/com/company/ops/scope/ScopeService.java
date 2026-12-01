package com.company.ops.scope;

import org.springframework.stereotype.Service;

@Service
public class ScopeService {

    private final ScopeResolver resolver;
    private final ScopeGuard guard;

    public ScopeService(ScopeResolver resolver, ScopeGuard guard) {
        this.resolver = resolver;
        this.guard = guard;
    }

    public ScopeContext context(long userId, Module module) {
        return resolver.resolve(userId, module);
    }

    public void assertWritable(long userId, Module module, Long projectId, Long contractId, Long assetId) {
        guard.assertWritable(context(userId, module), projectId, contractId, assetId);
    }
}
