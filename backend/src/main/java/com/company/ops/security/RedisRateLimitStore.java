package com.company.ops.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConditionalOnProperty(name = "ops.rate-limit.store", havingValue = "redis", matchIfMissing = true)
public class RedisRateLimitStore implements RateLimitStore {

    private static final String BLOCK_PREFIX = "login:block:";

    private final StringRedisTemplate redis;

    public RedisRateLimitStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long increment(String key, Duration ttl) {
        Long value = redis.opsForValue().increment(key);
        if (value != null && value == 1L) {
            redis.expire(key, ttl);
        }
        return value == null ? 0 : value;
    }

    @Override
    public boolean isBlocked(String key) {
        return Boolean.TRUE.equals(redis.hasKey(BLOCK_PREFIX + key));
    }

    @Override
    public void block(String key, Duration ttl) {
        redis.opsForValue().set(BLOCK_PREFIX + key, "1", ttl);
    }

    @Override
    public void reset(String key) {
        redis.delete(key);
        redis.delete(BLOCK_PREFIX + key);
    }
}
