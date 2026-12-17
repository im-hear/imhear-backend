package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.repository.RedisTokenGrantStore;
import com.imhear.backend.domain.member.service.VerificationTokens;
import com.imhear.backend.global.error.BusinessException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.*;
import org.springframework.data.redis.connection.lettuce.*;
import org.springframework.data.redis.core.StringRedisTemplate;

@EnabledIfEnvironmentVariable(named = "MEMBER_INTEGRATION", matches = "true")
class RefreshGrantStoreTests {
    private LettuceConnectionFactory factory;
    private StringRedisTemplate redis;
    private RedisTokenGrantStore store;
    private final TokenTtlPolicy policy =
            new TokenTtlPolicy(Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(8), 10);

    @BeforeEach
    void connect() {
        var standalone = new RedisStandaloneConfiguration(
                System.getenv().getOrDefault("MEMBER_REDIS_HOST", "127.0.0.1"),
                Integer.parseInt(System.getenv().getOrDefault("MEMBER_REDIS_PORT", "16389")));
        standalone.setDatabase(15);
        standalone.setPassword(System.getenv().getOrDefault("MEMBER_REDIS_PASSWORD", ""));
        factory = new LettuceConnectionFactory(
                standalone,
                LettuceClientConfiguration.builder()
                        .commandTimeout(Duration.ofSeconds(2))
                        .shutdownTimeout(Duration.ofMillis(100))
                        .build());
        factory.afterPropertiesSet();
        factory.start();
        redis = new StringRedisTemplate(factory);
        store = new RedisTokenGrantStore(redis, "imhear:grant:test:" + UUID.randomUUID());
    }

    @AfterEach
    void close() {
        if (factory != null) {
            factory.destroy();
        }
    }

    private RefreshHandle handle(String member) {
        return new RefreshHandle(member, UUID.randomUUID().toString(), VerificationTokens.create());
    }

    private static String hash(RefreshHandle handle) {
        return VerificationTokens.hash("refresh:" + handle.value());
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }

    @Test
    void physicalTtlIsBoundedAndAbsoluteLifetimeNeverSlides() {
        var first = handle(id());
        var original = store.issue(first.memberId(), first.sessionId(), hash(first), policy);
        var next = new RefreshHandle(first.memberId(), first.sessionId(), VerificationTokens.create());
        var rotated = store.rotate(first, hash(first), hash(next), policy);
        assertThat(rotated.absoluteExpiresAt()).isEqualTo(original.absoluteExpiresAt());
        assertThat(redis.getExpire(store.familyKey(first.memberId(), first.sessionId())))
                .isBetween(28795L, 28800L);
        assertThat(redis.opsForHash()
                        .values(store.familyKey(first.memberId(), first.sessionId()))
                        .toString())
                .doesNotContain(first.value(), first.secret(), next.value(), next.secret());
    }

    @Test
    void reusingSpentRefreshRevokesTheEntireFamily() {
        var first = handle(id());
        store.issue(first.memberId(), first.sessionId(), hash(first), policy);
        var next = new RefreshHandle(first.memberId(), first.sessionId(), VerificationTokens.create());
        store.rotate(first, hash(first), hash(next), policy);
        assertThatThrownBy(() -> store.rotate(first, hash(first), hash(next), policy))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code())
                        .isEqualTo("REFRESH_TOKEN_REUSED"));
        assertThatThrownBy(() -> store.assertActive(first.memberId(), first.sessionId()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> store.rotate(next, hash(next), hash(first), policy))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void unknownSecretCannotInvalidateAKnownFamily() {
        var first = handle(id());
        store.issue(first.memberId(), first.sessionId(), hash(first), policy);
        var forged = new RefreshHandle(first.memberId(), first.sessionId(), VerificationTokens.create());
        assertThatThrownBy(() -> store.rotate(forged, hash(forged), hash(first), policy))
                .isInstanceOf(BusinessException.class);
        store.assertActive(first.memberId(), first.sessionId());
    }

    @Test
    void concurrentRefreshProducesOneRotationAndThenRevokesOnReplay() throws Exception {
        var first = handle(id());
        store.issue(first.memberId(), first.sessionId(), hash(first), policy);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var barrier = new CyclicBarrier(2);
            Callable<String> task = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                var next = new RefreshHandle(first.memberId(), first.sessionId(), VerificationTokens.create());
                try {
                    store.rotate(first, hash(first), hash(next), policy);
                    return "OK";
                } catch (BusinessException error) {
                    return error.code();
                }
            };
            var one = executor.submit(task);
            var two = executor.submit(task);
            assertThat(List.of(one.get(5, TimeUnit.SECONDS), two.get(5, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder("OK", "REFRESH_TOKEN_REUSED");
        }
        assertThatThrownBy(() -> store.assertActive(first.memberId(), first.sessionId()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void logicalIdleExpiryIsEnforcedBeforePhysicalTtl() {
        var first = handle(id());
        store.issue(first.memberId(), first.sessionId(), hash(first), policy);
        redis.opsForHash().put(store.familyKey(first.memberId(), first.sessionId()), "idle", "1");
        assertThatThrownBy(() -> store.assertActive(first.memberId(), first.sessionId()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> store.rotate(first, hash(first), hash(first), policy))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void logoutAllCannotAffectAnotherMemberOrBeUndoneByANewLogin() {
        String member = id();
        var first = handle(member);
        var second = handle(member);
        var outsider = handle(id());
        for (var handle : List.of(first, second, outsider)) {
            store.issue(handle.memberId(), handle.sessionId(), hash(handle), policy);
        }
        store.revokeAll(member);
        var fresh = handle(member);
        store.issue(member, fresh.sessionId(), hash(fresh), policy);
        store.assertActive(member, fresh.sessionId());
        store.assertActive(outsider.memberId(), outsider.sessionId());
        assertThatThrownBy(() -> store.assertActive(member, first.sessionId())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> store.assertActive(member, second.sessionId())).isInstanceOf(BusinessException.class);
    }

    @Test
    void expiredKeyAndMissingIndexFailClosed() {
        var first = handle(id());
        store.issue(first.memberId(), first.sessionId(), hash(first), policy);
        redis.delete(store.familyKey(first.memberId(), first.sessionId()));
        assertThatThrownBy(() -> store.assertActive(first.memberId(), first.sessionId()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void sessionCountIsBounded() {
        String member = id();
        var limited = new TokenTtlPolicy(Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(8), 1);
        var first = handle(member);
        store.issue(member, first.sessionId(), hash(first), limited);
        var second = handle(member);
        assertThatThrownBy(() -> store.issue(member, second.sessionId(), hash(second), limited))
                .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code())
                        .isEqualTo("AUTH_SESSION_LIMIT"));
    }
}
