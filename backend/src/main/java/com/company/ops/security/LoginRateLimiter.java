package com.company.ops.security;

import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Account + IP login throttling. Five failures on one account or twenty on one
 * IP in the window block further attempts for the block duration.
 */
@Component
public class LoginRateLimiter {

    static final int ACCOUNT_LIMIT = 5;
    static final int IP_LIMIT = 20;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final Duration BLOCK = Duration.ofMinutes(15);

    private final RateLimitStore store;

    public LoginRateLimiter(RateLimitStore store) {
        this.store = store;
    }

    public void assertAllowed(String username, String ip) {
        if (store.isBlocked(accountKey(username))) {
            throw new LoginBlockedException("account temporarily locked");
        }
        if (ip != null && store.isBlocked(ipKey(ip))) {
            throw new LoginBlockedException("ip temporarily locked");
        }
    }

    public void onFailure(String username, String ip) {
        long accountFailures = store.increment(accountKey(username), WINDOW);
        if (accountFailures >= ACCOUNT_LIMIT) {
            store.block(accountKey(username), BLOCK);
        }
        if (ip != null) {
            long ipFailures = store.increment(ipKey(ip), WINDOW);
            if (ipFailures >= IP_LIMIT) {
                store.block(ipKey(ip), BLOCK);
            }
        }
    }

    public void onSuccess(String username, String ip) {
        store.reset(accountKey(username));
    }

    private String accountKey(String username) {
        return "login:fail:account:" + username;
    }

    private String ipKey(String ip) {
        return "login:fail:ip:" + ip;
    }
}
