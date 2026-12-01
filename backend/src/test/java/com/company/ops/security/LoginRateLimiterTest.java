package com.company.ops.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginRateLimiterTest {

    private final LoginRateLimiter limiter = new LoginRateLimiter(new InMemoryRateLimitStore());

    @Test
    void accountIsBlockedAfterFiveFailures() {
        for (int i = 0; i < 5; i++) {
            limiter.onFailure("zhangsan", "10.0.0.1");
        }
        assertThatThrownBy(() -> limiter.assertAllowed("zhangsan", "10.0.0.1"))
                .isInstanceOf(LoginBlockedException.class)
                .hasMessageContaining("account");
    }

    @Test
    void ipIsBlockedAfterTwentyFailuresAcrossAccounts() {
        for (int i = 0; i < 20; i++) {
            limiter.onFailure("user" + i, "10.0.0.2");
        }
        assertThatThrownBy(() -> limiter.assertAllowed("fresh", "10.0.0.2"))
                .isInstanceOf(LoginBlockedException.class)
                .hasMessageContaining("ip");
    }

    @Test
    void successfulLoginResetsAccountCounter() {
        for (int i = 0; i < 4; i++) {
            limiter.onFailure("lisi", "10.0.0.3");
        }
        limiter.onSuccess("lisi", "10.0.0.3");
        limiter.onFailure("lisi", "10.0.0.4");
        limiter.assertAllowed("lisi", "10.0.0.4");
    }
}
