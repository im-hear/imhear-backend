package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.member.repository.AuthRateLimiter;
import com.imhear.backend.global.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class AuthRateLimiterTests {
    @Test
    void onlyKnownConnectionFailureBecomesServiceUnavailable() {
        var redis = mock(StringRedisTemplate.class);
        var cause = new RedisConnectionFailureException("private-redis-location");
        doThrow(cause).when(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
        assertThatThrownBy(() -> new AuthRateLimiter(redis, "test").check("login", "127.0.0.1", null))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.code()).isEqualTo("AUTH_SERVICE_UNAVAILABLE");
                    assertThat(error.getCause()).isSameAs(cause);
                });
    }

    @Test
    void scriptAndUnclassifiedDataErrorsRemainInternalFailures() {
        var redis = mock(StringRedisTemplate.class);
        var cause = new InvalidDataAccessApiUsageException("private-script-error");
        doThrow(cause).when(redis).execute(any(RedisScript.class), anyList(), any(Object[].class));
        assertThatThrownBy(() -> new AuthRateLimiter(redis, "test").check("login", "127.0.0.1", null))
                .isSameAs(cause);
    }
}
