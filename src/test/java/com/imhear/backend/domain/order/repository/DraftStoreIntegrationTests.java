package com.imhear.backend.domain.order.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.imhear.backend.domain.member.config.MemberPersistenceConfiguration;
import com.imhear.backend.domain.member.domain.Member;
import com.imhear.backend.domain.member.repository.MemberRepository;
import com.imhear.backend.domain.order.dto.OrderDraft;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@EnabledIfEnvironmentVariable(named = "MEMBER_INTEGRATION", matches = "true")
@SpringBootTest(
        classes = MemberPersistenceConfiguration.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
            "member.enabled=true",
            "member.db-url=${MEMBER_TEST_DB_URL:jdbc:mysql://127.0.0.1:13316/imhear_member_test}"
        })
class DraftStoreIntegrationTests {
    @Autowired
    MemberRepository members;

    @Autowired
    DraftStore store;

    @Test
    void simultaneousRequestsKeepOneImmutableOwnerScopedDraft() throws Exception {
        var memberId = uuid();
        var account = uuid();
        var key = uuid();
        var now = Instant.parse("2026-01-01T00:00:00.123456Z");
        var member = new Member(memberId, memberId + "@example.test", "테스트", false, now);
        member.activate(now);
        members.saveAndFlush(member);
        var first = new OrderDraft(
                uuid(),
                account,
                "000001",
                "BUY",
                "LIMIT",
                "999999999999",
                "999999999999",
                "999999999999",
                "999999999998000000000001",
                now,
                now.plusSeconds(60));
        var second = new OrderDraft(
                uuid(), account, "000002", "SELL", "MARKET", null, "2", "3000", "6000", now, now.plusSeconds(90));

        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return store.saveOrGet(memberId, key, first);
            });
            var b = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return store.saveOrGet(memberId, key, second);
            });
            var winner = a.get(15, TimeUnit.SECONDS);
            assertThat(winner).isIn(first, second).isEqualTo(b.get(15, TimeUnit.SECONDS));
            var loser = winner.equals(first) ? second : first;
            assertThat(store.findById(memberId, account, loser.draftId())).isEmpty();
            assertThat(store.findByKey(memberId, account, key)).contains(winner);
            assertThat(store.findById(memberId, account, winner.draftId())).contains(winner);
            assertThat(store.findByKey(uuid(), account, key)).isEmpty();
            assertThat(store.findById(memberId, uuid(), winner.draftId())).isEmpty();
            assertThat(store.findById(uuid(), account, winner.draftId())).isEmpty();
            assertThat(store.saveOrGet(memberId, uuid(), loser)).isEqualTo(loser);
        }
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }
}
