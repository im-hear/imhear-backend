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
class ExecutionStoreIntegrationTests {
    @Autowired
    MemberRepository members;

    @Autowired
    DraftStore drafts;

    @Autowired
    ExecutionStore executions;

    @Autowired
    javax.sql.DataSource dataSource;

    private final String member = uuid();
    private final String account = uuid();
    private final Instant now = Instant.parse("2026-01-01T00:00:00.123456Z");

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        var owner = new Member(member, member + "@example.test", "테스트", false, now);
        owner.activate(now);
        members.saveAndFlush(owner);
    }

    private String draft() {
        var draft = new OrderDraft(
                uuid(), account, "000001", "BUY", "LIMIT", "3000", "2", "3000", "6000", now, now.plusSeconds(60));
        return drafts.saveOrGet(member, uuid(), draft).draftId();
    }

    @Test
    void duplicateClaimAndLateCompletionPreserveOneFinalResult() throws Exception {
        String id = draft();
        assertThat(executions.claim(uuid(), account, id, now)).isFalse();
        assertThat(executions.claim(member, uuid(), id, now)).isFalse();
        assertThat(executions.claim(member, account, id, now.plusSeconds(60))).isFalse();
        race(id, id);
        assertThat(executions.find(member, uuid(), id)).isEmpty();
        assertThat(executions.find(uuid(), account, id)).isEmpty();
        var result = executions.finish(member, account, id, "ACCEPTED", "0000123", now.plusSeconds(1));
        assertThat(result.orderNumber()).isEqualTo("0000123");
        assertThat(result.status()).isEqualTo("ACCEPTED");
        assertThat(executions.finish(member, account, id, "UNKNOWN", null, now.plusSeconds(2)))
                .isEqualTo(result);
        assertThat(executions.claim(member, account, id, now.plusSeconds(3))).isFalse();
        var jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        assertThat(jdbc.queryForList(
                        "select status from order_execution_outbox where draft_id = ? order by occurred_at",
                        String.class,
                        id))
                .containsExactly("SUBMITTING", "ACCEPTED");
    }

    @Test
    void pendingClaimBlocksOtherDraftsUntilDefinitiveResult() throws Exception {
        String first = draft();
        String second = draft();
        boolean won = race(first, second);
        String winner = won ? first : second;
        String loser = won ? second : first;
        assertThat(executions.find(member, account, loser)).isEmpty();
        assertThat(executions.find(member, account, winner).orElseThrow().status())
                .isEqualTo("SUBMITTING");
        executions.finish(member, account, winner, "REJECTED", null, now.plusSeconds(1));
        assertThat(executions.claim(member, account, loser, now.plusSeconds(2))).isTrue();
        executions.finish(member, account, loser, "UNKNOWN", null, now.plusSeconds(3));
        assertThat(executions.claim(member, account, draft(), now.plusSeconds(4)))
                .isFalse();
    }

    private boolean race(String a, String b) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return executions.claim(member, account, a, now);
            });
            var right = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return executions.claim(member, account, b, now);
            });
            boolean won = left.get(15, TimeUnit.SECONDS);
            assertThat(right.get(15, TimeUnit.SECONDS)).isNotEqualTo(won);
            return won;
        }
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }
}
