package com.company.ops.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * In-memory bean for tests / single-node fallback; selected with
 * ops.rate-limit.store=memory.
 */
@Component
@ConditionalOnProperty(name = "ops.rate-limit.store", havingValue = "memory")
public class InMemoryRateLimitStoreBean extends InMemoryRateLimitStore {
}
