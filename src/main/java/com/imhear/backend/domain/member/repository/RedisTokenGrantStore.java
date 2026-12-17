package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import java.time.Instant;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/** 하나의 회원 hash slot 안에서 회전·재사용 폐기·TTL을 Lua로 원자 처리한다. */
public class RedisTokenGrantStore {
    private final StringRedisTemplate redis;
    private final String namespace;
    private static final DefaultRedisScript<String> ISSUE = script("issue");
    private static final DefaultRedisScript<String> ROTATE = script("rotate");
    private static final DefaultRedisScript<String> ACTIVE = script("active");
    private static final DefaultRedisScript<String> REVOKE = script("revoke");
    private static final DefaultRedisScript<String> REVOKE_ALL = script("revoke-all");

    public RedisTokenGrantStore(StringRedisTemplate redis, String namespace) {
        if (namespace == null || !namespace.matches("[A-Za-z0-9:_-]{1,100}")) {
            throw new IllegalArgumentException("Invalid grant namespace");
        }
        this.redis = redis;
        this.namespace = namespace;
    }

    public TokenGrant issue(String memberId, String sessionId, String hash, TokenTtlPolicy policy) {
        return grant(
                run(
                        ISSUE,
                        keys(memberId, sessionId),
                        memberId,
                        hash,
                        Long.toString(policy.refreshIdle().toSeconds()),
                        Long.toString(policy.absolute().toSeconds()),
                        Integer.toString(policy.maxSessions()),
                        sessionId),
                memberId,
                sessionId);
    }

    public TokenGrant rotate(RefreshHandle handle, String previousHash, String nextHash, TokenTtlPolicy policy) {
        return grant(
                run(
                        ROTATE,
                        keys(handle.memberId(), handle.sessionId()),
                        handle.memberId(),
                        previousHash,
                        nextHash,
                        Long.toString(policy.refreshIdle().toSeconds()),
                        handle.sessionId()),
                handle.memberId(),
                handle.sessionId());
    }

    public void assertActive(String memberId, String sessionId) {
        grant(run(ACTIVE, keys(memberId, sessionId), memberId, sessionId), memberId, sessionId);
    }

    public void revoke(RefreshHandle handle, String hash) {
        run(REVOKE, keys(handle.memberId(), handle.sessionId()), hash, handle.sessionId());
    }

    public void revokeAll(String memberId) {
        run(REVOKE_ALL, List.of(indexKey(memberId)), familyPrefix(memberId));
    }

    public String familyKey(String memberId, String sessionId) {
        requireUuid(memberId);
        requireUuid(sessionId);
        return familyPrefix(memberId) + sessionId;
    }

    private String familyPrefix(String memberId) {
        requireUuid(memberId);
        return namespace + ":{" + memberId + "}:family:";
    }

    private String indexKey(String memberId) {
        requireUuid(memberId);
        return namespace + ":{" + memberId + "}:families";
    }

    private List<String> keys(String memberId, String sessionId) {
        return List.of(familyKey(memberId, sessionId), indexKey(memberId));
    }

    private static void requireUuid(String value) {
        if (!RefreshHandle.uuid(value)) {
            throw new IllegalArgumentException("Invalid grant identity");
        }
    }

    private String run(DefaultRedisScript<String> script, List<String> keys, String... arguments) {
        try {
            String value = redis.execute(script, keys, (Object[]) arguments);
            if (value == null) {
                throw new IllegalStateException("Missing grant result");
            }
            return value;
        } catch (RedisConnectionFailureException | QueryTimeoutException error) {
            throw new BusinessException(MemberError.AUTH_SERVICE_UNAVAILABLE, error);
        }
    }

    private static TokenGrant grant(String result, String memberId, String sessionId) {
        String[] fields = result.split(":", -1);
        if (fields.length != 4) {
            throw new IllegalStateException("Invalid grant result");
        }
        switch (fields[0]) {
            case "OK" -> {
                return new TokenGrant(
                        memberId,
                        sessionId,
                        Instant.ofEpochSecond(Long.parseLong(fields[1])),
                        Instant.ofEpochSecond(Long.parseLong(fields[2])),
                        Instant.ofEpochSecond(Long.parseLong(fields[3])));
            }
            case "REUSED" -> throw new BusinessException(MemberError.REFRESH_TOKEN_REUSED);
            case "INVALID" -> throw new BusinessException(MemberError.REFRESH_TOKEN_INVALID);
            case "LIMIT" -> throw new BusinessException(MemberError.AUTH_SESSION_LIMIT);
            default -> throw new IllegalStateException("Unexpected grant result");
        }
    }

    private static DefaultRedisScript<String> script(String name) {
        var script = new DefaultRedisScript<String>();
        script.setResultType(String.class);
        script.setLocation(new ClassPathResource("redis/member/" + name + ".lua"));
        return script;
    }
}
