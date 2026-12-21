package com.imhear.backend.domain.order.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.member.config.MemberPersistenceConfiguration;
import com.imhear.backend.domain.member.domain.Member;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.repository.MemberRepository;
import com.imhear.backend.domain.member.service.OrderPasskeyService;
import com.imhear.backend.domain.order.dto.OrderDraft;
import com.imhear.backend.domain.order.service.OrderService;
import com.imhear.backend.domain.order.service.PaperOrderService;
import com.imhear.backend.global.error.BusinessException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
    JpaExecutionStore executions;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    javax.sql.DataSource dataSource;

    private final String member = uuid();
    private final String account = uuid();
    private final Instant now = Instant.parse("2026-01-01T00:00:00.123456Z");

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        createMember(member);
    }

    private void createMember(String member) {
        var owner = new Member(member, member + "@example.test", "테스트", false, now);
        owner.activate(now);
        members.saveAndFlush(owner);
    }

    private String draft() {
        return draft(member, account);
    }

    private String draft(String member, String account) {
        var draft = new OrderDraft(
                uuid(), account, "000001", "BUY", "LIMIT", "3000", "2", "3000", "6000", now, now.plusSeconds(60));
        return drafts.saveOrGet(member, uuid(), draft).draftId();
    }

    @Test
    void duplicateClaimAndLateCompletionPreserveOneFinalResult() throws Exception {
        String id = draft();
        assertThat(executions.claim(uuid(), account, id, uuid(), now)).isFalse();
        assertThat(executions.claim(member, uuid(), id, uuid(), now)).isFalse();
        assertThat(executions.claim(member, account, id, uuid(), now.plusSeconds(60)))
                .isFalse();
        race(id, id);
        assertThat(executions.find(member, uuid(), id)).isEmpty();
        assertThat(executions.find(uuid(), account, id)).isEmpty();
        var result = executions.finish(member, account, id, "ACCEPTED", "0000123", now.plusSeconds(1));
        assertThat(result.orderNumber()).isEqualTo("0000123");
        assertThat(result.status()).isEqualTo("ACCEPTED");
        assertThat(executions.finish(member, account, id, "UNKNOWN", null, now.plusSeconds(2)))
                .isEqualTo(result);
        assertThat(executions.claim(member, account, id, uuid(), now.plusSeconds(3)))
                .isFalse();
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
        assertThat(executions.claim(member, account, loser, uuid(), now.plusSeconds(2)))
                .isTrue();
        executions.finish(member, account, loser, "UNKNOWN", null, now.plusSeconds(3));
        assertThat(executions.claim(member, account, draft(), uuid(), now.plusSeconds(4)))
                .isFalse();
    }

    @Test
    void contentionAcrossDraftsKeepsOneClaimAndOneEvent() throws Exception {
        var ids = List.of(draft(), draft(), draft(), draft());
        int callers = 16;
        var start = new CyclicBarrier(callers);
        var results = new ArrayList<Future<Boolean>>();
        try (var executor = Executors.newFixedThreadPool(callers)) {
            for (int i = 0; i < callers; i++) {
                String id = ids.get(i % ids.size());
                results.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return executions.claim(member, account, id, uuid(), now);
                }));
            }
            int wins = 0;
            for (var result : results) {
                if (result.get(20, TimeUnit.SECONDS)) wins++;
            }
            assertThat(wins).isOne();
        }
        String winner = executions.pending(member, account).orElseThrow().draftId();
        assertThat(ids).contains(winner);
        assertThat(executions.pending(uuid(), account)).isEmpty();
        assertThat(executions.pending(member, uuid())).isEmpty();
        assertThat(new JdbcTemplate(dataSource)
                        .queryForList(
                                """
                SELECT o.draft_id FROM order_execution_outbox o JOIN order_drafts d ON d.draft_id=o.draft_id
                WHERE d.account_id=?
                """,
                                String.class,
                                account))
                .containsExactly(winner);
        var unknown = executions.finish(member, account, winner, "UNKNOWN", null, now);
        assertThat(executions.pending(member, account)).contains(unknown);
    }

    @Test
    void duplicateResultEventRollsBackResultAndPendingAccountRelease() {
        String id = draft();
        assertThat(executions.claim(member, account, id, uuid(), now)).isTrue();
        // 실제 MySQL 트랜잭션 안에서 같은 결과를 두 번 기록해 두 번째 INSERT만 실패시킨다.
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                    assertThat(executions.complete(member, account, id, "ACCEPTED", "001", now, null))
                            .isOne();
                    assertThat(executions.recordResult(id, "ACCEPTED")).isOne();
                    executions.recordResult(id, "ACCEPTED");
                }))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(executions.pending(member, account).orElseThrow().status()).isEqualTo("SUBMITTING");
        assertThat(executions.claim(member, account, draft(), uuid(), now)).isFalse();
        assertThat(new JdbcTemplate(dataSource)
                        .queryForList("SELECT status FROM order_execution_outbox WHERE draft_id=?", String.class, id))
                .containsExactly("SUBMITTING");
        assertThat(executions
                        .finish(member, account, id, "ACCEPTED", "001", now)
                        .orderNumber())
                .isEqualTo("001");
    }

    @Test
    void persistsRejectionReasonAndMonotonicMicrosecondTimestamp() {
        String id = draft();
        assertThat(executions.claim(member, account, id, uuid(), now.plusNanos(999)))
                .isTrue();
        assertThat(executions.pending(member, account).orElseThrow().updatedAt())
                .isEqualTo(now);
        var result = executions.finish(
                member, account, id, "REJECTED", null, now.minusSeconds(1), "PAPER_ACCOUNT_CAPACITY_EXCEEDED");
        assertThat(result.updatedAt()).isEqualTo(now.plusNanos(1000));
        assertThat(result.failureCode()).isEqualTo("PAPER_ACCOUNT_CAPACITY_EXCEEDED");
        assertThat(executions.pending(member, account)).isEmpty();
        assertThat(executions.finish(member, account, id, "UNKNOWN", null, now)).isEqualTo(result);
    }

    @Test
    void databaseRejectsInvalidOwnershipNumbersOutboxAndResultRewrites() {
        String id = draft();
        var jdbc = new JdbcTemplate(dataSource);
        String insert =
                """
                INSERT INTO order_executions (draft_id,member_id,account_id,claim_token,status,updated_at)
                VALUES (?,?,?,UUID(),'SUBMITTING',NOW(6))
                """;
        assertThatThrownBy(() -> jdbc.update(insert, id, uuid(), account)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbc.update(insert, id, member, uuid())).isInstanceOf(DataAccessException.class);
        assertThat(executions.claim(member, account, id, uuid(), now)).isTrue();
        for (String number : List.of("0000", " 1", "A1", "1.2", "1\n", "123456789012345678901")) {
            assertThatThrownBy(() -> jdbc.update(
                            "UPDATE order_executions SET status='ACCEPTED',order_number=? WHERE draft_id=?",
                            number,
                            id))
                    .isInstanceOf(DataAccessException.class);
        }
        for (String invalid : List.of(
                "status='unknown'",
                "status='INVALID'",
                "claim_token=UUID()",
                "failure_code='PAPER_ACCOUNT_EXPIRED'",
                "status='REJECTED',failure_code='invalid text'")) {
            assertThatThrownBy(() -> jdbc.update("UPDATE order_executions SET " + invalid + " WHERE draft_id=?", id))
                    .isInstanceOf(DataAccessException.class);
        }
        assertThatThrownBy(() -> jdbc.update(
                        """
                INSERT INTO order_execution_outbox (draft_id,status,occurred_at,claim_token)
                SELECT draft_id,'REJECTED',updated_at,claim_token FROM order_executions WHERE draft_id=?
                """,
                        id))
                .isInstanceOf(DataAccessException.class);
        executions.finish(member, account, id, "UNKNOWN", null, now);
        assertThatThrownBy(() -> jdbc.update("UPDATE order_executions SET status='REJECTED' WHERE draft_id=?", id))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void interruptedAfterDispatchFreshServiceReadsCommittedClaimEvenAfterExpiry() {
        var id = draft();
        var key = uuid();
        var clock = Clock.fixed(now, ZoneOffset.UTC);
        var broker = mock(AccountService.class);
        var auth = mock(OrderPasskeyService.class);
        var user = new MemberIdentity(member, "session");
        var proof = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
        var storage = Optional.<ExecutionStore>of(executions);
        var orders = new OrderService(broker, Optional.of(drafts), clock, Duration.ofMinutes(1));
        var first = new PaperOrderService(orders, broker, Optional.of(auth), storage, clock, true);
        // Error로 전송 이후 정상 반환과 예외 처리 경로를 모두 건너뛰어 커밋된 선점만 남긴다.
        class SimulatedStop extends Error {}
        when(broker.submitPaper(eq(member), eq(account), any(), anyBoolean(), any(), any(), any()))
                .thenThrow(new SimulatedStop());
        assertThatThrownBy(() -> first.execute(user, account, id, key, "challenge", proof))
                .isInstanceOf(SimulatedStop.class);
        var later = Clock.offset(clock, Duration.ofHours(2));
        var fresh = new PaperOrderService(
                new OrderService(broker, Optional.of(drafts), later, Duration.ofMinutes(1)),
                broker,
                Optional.empty(),
                storage,
                later,
                false);
        var replay = fresh.execute(user, account, id, key, "challenge", proof);
        assertThat(replay.status()).isEqualTo("SUBMITTING");
        assertThat(fresh.pending(user, account)).contains(replay);
        assertThat(fresh.result(user, account, id)).isEqualTo(replay);
        verify(broker).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    @Test
    void oneHundredAuthorizedDraftsCompetingForSameMemberKeyCommitOnlyOneExecution() throws Exception {
        String key = uuid();
        int contenders = 100;
        var start = new CyclicBarrier(contenders);
        var results = new ArrayList<Future<String>>();
        var accounts = new ArrayList<String>();
        var ids = new ArrayList<String>();
        for (int i = 0; i < contenders; i++) {
            String target = uuid();
            accounts.add(target);
            ids.add(draft(member, target));
        }
        var winners = new ArrayList<String>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < contenders; i++) {
                String target = accounts.get(i);
                String id = ids.get(i);
                results.add(executor.submit(() -> {
                    start.await(15, TimeUnit.SECONDS);
                    try {
                        assertThat(executions.claim(member, target, id, key, now))
                                .isTrue();
                        return id;
                    } catch (BusinessException conflict) {
                        assertThat(conflict.code()).isEqualTo("ORDER_IDEMPOTENCY_CONFLICT");
                        return null;
                    }
                }));
            }
            for (var result : results) {
                String winner = result.get(30, TimeUnit.SECONDS);
                if (winner != null) winners.add(winner);
            }
        }
        assertThat(winners).hasSize(1);
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForList("SELECT draft_id FROM order_executions WHERE member_id=?", String.class, member))
                .containsExactlyElementsOf(winners);
        assertThat(jdbc.queryForList(
                        "SELECT draft_id FROM order_execution_keys WHERE member_id=?", String.class, member))
                .containsExactlyElementsOf(winners);
        assertThat(jdbc.queryForList(
                        """
                SELECT o.draft_id FROM order_execution_outbox o JOIN order_drafts d ON d.draft_id=o.draft_id
                WHERE d.member_id=?
                """,
                        String.class,
                        member))
                .containsExactlyElementsOf(winners);
    }

    @Test
    void replayBindsAliasesToOriginalDraftAndKeysAreIndependentAcrossMembers() {
        String id = draft();
        String other = draft();
        String key = uuid();
        String alias = uuid();
        assertThat(executions.replay(member, account, id, key)).isEmpty();
        assertThat(executions.claim(member, account, id, key, now)).isTrue();
        assertThat(executions.claim(member, account, id, key, now)).isFalse();
        var pending = executions.pending(member, account);
        assertThat(executions.replay(member, account, id, key)).isEqualTo(pending);
        assertThat(executions.replay(member, account, id, alias)).isEqualTo(pending);
        var result = executions.finish(member, account, id, "ACCEPTED", "0123", now);
        assertThat(executions.replay(member, account, id, alias)).contains(result);
        for (String existing : List.of(key, alias)) {
            assertThatThrownBy(() -> executions.replay(member, account, other, existing))
                    .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code())
                            .isEqualTo("ORDER_IDEMPOTENCY_CONFLICT"));
            assertThatThrownBy(() -> executions.replay(member, uuid(), id, existing))
                    .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code())
                            .isEqualTo("ORDER_IDEMPOTENCY_CONFLICT"));
            assertThatThrownBy(() -> executions.claim(member, account, other, existing, now))
                    .isInstanceOfSatisfying(BusinessException.class, error -> assertThat(error.code())
                            .isEqualTo("ORDER_IDEMPOTENCY_CONFLICT"));
        }
        String secondMember = uuid();
        createMember(secondMember);
        assertThat(executions.replay(secondMember, account, id, key)).isEmpty();
        assertThat(executions.claim(secondMember, account, draft(secondMember, account), key, now))
                .isTrue();
    }

    @Test
    void unexecutedBusyAndExpiredDraftsDoNotConsumeKey() {
        String key = uuid();
        String first = draft();
        String busy = draft();
        assertThat(executions.replay(member, account, first, key)).isEmpty();
        assertThat(executions.claim(member, account, first, key, now.plusSeconds(60)))
                .isFalse();
        assertThat(executions.claim(member, account, first, uuid(), now)).isTrue();
        assertThat(executions.claim(member, account, busy, key, now)).isFalse();
        executions.finish(member, account, first, "REJECTED", null, now);
        assertThat(executions.claim(member, account, draft(), key, now)).isTrue();
    }

    @Test
    void failedKeyInsertRollsBackClaimAndOutbox() {
        String id = draft();
        assertThatThrownBy(() -> executions.claim(member, account, id, "invalid-key", now))
                .isInstanceOf(DataAccessException.class);
        assertThat(executions.find(member, account, id)).isEmpty();
        assertThat(new JdbcTemplate(dataSource)
                        .queryForList("SELECT status FROM order_execution_outbox WHERE draft_id=?", String.class, id))
                .isEmpty();
        assertThat(executions.claim(member, account, id, uuid(), now)).isTrue();
    }

    private boolean race(String a, String b) throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var left = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return executions.claim(member, account, a, uuid(), now);
            });
            var right = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return executions.claim(member, account, b, uuid(), now);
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
