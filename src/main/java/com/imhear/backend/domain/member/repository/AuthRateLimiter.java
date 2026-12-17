package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** Redis의 원자적 고정 구간 카운터. 계정·IP를 함께 제한하고 원문은 키에 남기지 않는다. */
public class AuthRateLimiter {
    private static final DefaultRedisScript<Long> COUNT = new DefaultRedisScript<>(
            "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],ARGV[1]) end; return n",
            Long.class);
    private final StringRedisTemplate redis;
    private final String namespace;

    public AuthRateLimiter(StringRedisTemplate redis, String namespace) {
        this.namespace = namespace;
        this.redis = redis;
    }

    public void check(String operation, String address, String email) {
        int seconds = operation.equals("login") || operation.equals("verify") || operation.equals("csrf") ? 900 : 3600;
        count(
                operation + ":ip:" + digest(address),
                seconds,
                operation.equals("csrf") ? 120 : operation.equals("login") ? 50 : 20);
        if (email != null) {
            count(operation + ":email:" + digest(email), seconds, operation.equals("login") ? 10 : 3);
        }
    }

    private void count(String key, int seconds, int max) {
        try {
            Long count = redis.execute(COUNT, List.of(namespace + ":" + key), Integer.toString(seconds));
            if (count == null) {
                throw new IllegalStateException("Rate counter returned no result");
            }
            if (count > max) {
                throw new BusinessException(MemberError.AUTH_RATE_LIMITED);
            }
        } catch (RedisConnectionFailureException | QueryTimeoutException error) {
            throw new BusinessException(MemberError.AUTH_SERVICE_UNAVAILABLE, error);
        }
    }

    private static String digest(String value) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
    }
}
