package com.company.ops.security;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** In-memory store for tests and single-node fallback. */
public class InMemoryRateLimitStore implements RateLimitStore {

    private record Counter(AtomicLong value, AtomicLong expiresAt) {
    }

    private final ConcurrentHashMap<String, Counter> counters = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> blockedUntil = new ConcurrentHashMap<>();

    @Override
    public long increment(String key, Duration ttl) {
        long now = System.currentTimeMillis();
        Counter counter = counters.compute(key, (k, old) -> {
            if (old == null || old.expiresAt().get() <= now) {
                return new Counter(new AtomicLong(1), new AtomicLong(now + ttl.toMillis()));
            }
            old.value().incrementAndGet();
            return old;
        });
        return counter.value().get();
    }

    @Override
    public boolean isBlocked(String key) {
        Long until = blockedUntil.get(key);
        if (until == null) {
            return false;
        }
        if (until <= System.currentTimeMillis()) {
            blockedUntil.remove(key);
            return false;
        }
        return true;
    }

    @Override
    public void block(String key, Duration ttl) {
        blockedUntil.put(key, System.currentTimeMillis() + ttl.toMillis());
    }

    @Override
    public void reset(String key) {
        counters.remove(key);
        blockedUntil.remove(key);
    }
}
