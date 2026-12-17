package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.config.PasskeySettings;
import com.imhear.backend.domain.member.domain.PasskeyState;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.service.VerificationTokens;
import com.imhear.backend.global.error.BusinessException;
import java.time.Duration;
import java.util.List;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import tools.jackson.databind.ObjectMapper;

/** 일회 상태는 Redis에서 만료·소비한다. 소실 시 확인·인증을 새로 진행한다. */
public class PasskeyStateStore {
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final String prefix;
    private static final DefaultRedisScript<String> TAKE = new DefaultRedisScript<>(
            """
            local value=redis.call('GET',KEYS[1])
            if not value then return nil end
            if ARGV[1]~='' and cjson.decode(value).binding~=ARGV[1] then return nil end
            redis.call('DEL',KEYS[1])
            return value
            """,
            String.class);
    private static final DefaultRedisScript<Long> REPLACE_MAIL = new DefaultRedisScript<>(
            """
            local previous=redis.call('GET',KEYS[1])
            if previous then redis.call('DEL',previous) end
            redis.call('SET',KEYS[2],ARGV[1],'EX',900)
            redis.call('SET',KEYS[1],KEYS[2],'EX',900)
            return 1
            """,
            Long.class);
    private static final DefaultRedisScript<String> TAKE_MAIL = new DefaultRedisScript<>(
            """
            if redis.call('GET',KEYS[2])~=KEYS[1] then return nil end
            local value=redis.call('GET',KEYS[1])
            redis.call('DEL',KEYS[1],KEYS[2])
            return value
            """,
            String.class);

    public PasskeyStateStore(StringRedisTemplate redis, ObjectMapper json, PasskeySettings settings) {
        this.redis = redis;
        this.json = json;
        prefix = settings.namespace() + ":{journeys}:";
    }

    public void mail(String secret, PasskeyState state) {
        access(() -> redis.execute(
                REPLACE_MAIL, List.of(mailPointer(state), key("mail", secret)), json.writeValueAsString(state)));
    }

    public PasskeyState consumeMail(String secret) {
        var state = read("mail", secret);
        return decode(access(() -> redis.execute(TAKE_MAIL, List.of(key("mail", secret), mailPointer(state)))));
    }

    public void put(String type, String secret, PasskeyState state, Duration ttl) {
        access(() -> {
            redis.opsForValue().set(key(type, secret), json.writeValueAsString(state), ttl);
            return true;
        });
    }

    public PasskeyState read(String type, String secret) {
        return decode(access(() -> redis.opsForValue().get(key(type, secret))));
    }

    public PasskeyState consume(String type, String secret, String binding) {
        return decode(access(() -> redis.execute(TAKE, List.of(key(type, secret)), binding)));
    }

    public void remove(String type, String secret) {
        access(() -> redis.delete(key(type, secret)));
    }

    private String mailPointer(PasskeyState state) {
        return prefix + "latest:" + VerificationTokens.hash(state.kind() + ":" + state.email());
    }

    private String key(String type, String secret) {
        if (secret == null || !secret.matches("[A-Za-z0-9_-]{43}")) throw invalid();
        return prefix + type + ":" + VerificationTokens.hash(secret);
    }

    private PasskeyState decode(String value) {
        if (value == null) throw invalid();
        return json.readValue(value, PasskeyState.class);
    }

    private <T> T access(java.util.function.Supplier<T> operation) {
        try {
            return operation.get();
        } catch (RedisConnectionFailureException | QueryTimeoutException error) {
            throw new BusinessException(MemberError.AUTH_SERVICE_UNAVAILABLE, error);
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
    }
}
