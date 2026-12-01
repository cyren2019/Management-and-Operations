package com.company.ops.security;

import java.time.Duration;

public interface RateLimitStore {
    long increment(String key, Duration ttl);

    boolean isBlocked(String key);

    void block(String key, Duration ttl);

    void reset(String key);
}
