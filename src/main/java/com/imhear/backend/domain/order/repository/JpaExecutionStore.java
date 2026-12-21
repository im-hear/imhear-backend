package com.imhear.backend.domain.order.repository;

import com.imhear.backend.domain.order.domain.ExecutionEntity;
import com.imhear.backend.domain.order.dto.Execution;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Transactional(transactionManager = "memberTransactionManager", readOnly = true)
public interface JpaExecutionStore extends Repository<ExecutionEntity, String>, ExecutionStore {
    @Override
    @Query(
            """
            select new com.imhear.backend.domain.order.dto.Execution(e.draftId, e.status, e.orderNumber, e.updatedAt, e.failureCode)
            from ExecutionEntity e where e.memberId = ?1 and e.accountId = ?2 and e.draftId = ?3
            """)
    Optional<Execution> find(String memberId, String accountId, String draftId);

    @Override
    @Query(
            """
            select new com.imhear.backend.domain.order.dto.Execution(e.draftId, e.status, e.orderNumber, e.updatedAt, e.failureCode)
            from ExecutionEntity e where e.memberId = ?1 and e.pendingAccount = ?2
            """)
    Optional<Execution> pending(String memberId, String accountId);

    // DB 커밋이 성공한 호출자만 증권사에 전송한다. SUBMITTING과 UNKNOWN은 계좌별 후속 전송을 막는다.
    @Override
    @Transactional(
            transactionManager = "memberTransactionManager",
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    default boolean claim(String memberId, String accountId, String draftId, Instant now) {
        var token = UUID.randomUUID().toString();
        insertClaim(memberId, accountId, draftId, now.truncatedTo(ChronoUnit.MICROS), token);
        // JDBC의 중복 키 갱신 건수는 연결 옵션에 따라 달라지므로 토큰으로 최초 삽입을 확인한다.
        return recordClaim(draftId, token) == 1;
    }

    @Modifying
    @Query(
            value =
                    """
            INSERT INTO order_executions (draft_id, member_id, account_id, claim_token, status, updated_at)
            SELECT d.draft_id, d.member_id, d.account_id, ?5, 'SUBMITTING', ?4
            FROM order_drafts d
            WHERE d.member_id = ?1 AND d.account_id = ?2 AND d.draft_id = ?3 AND d.expires_at > ?4
            ON DUPLICATE KEY UPDATE claim_token = claim_token
            """,
            nativeQuery = true)
    void insertClaim(String memberId, String accountId, String draftId, Instant now, String token);

    @Modifying
    @Query(
            value =
                    """
            INSERT INTO order_execution_outbox (draft_id, status, occurred_at, claim_token)
            SELECT draft_id, status, updated_at, claim_token FROM order_executions WHERE draft_id = ?1 AND claim_token = ?2
            """,
            nativeQuery = true)
    int recordClaim(String draftId, String token);

    @Override
    @Transactional(
            transactionManager = "memberTransactionManager",
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    default Execution finish(
            String memberId,
            String accountId,
            String draftId,
            String status,
            String orderNumber,
            Instant now,
            String failureCode) {
        if (!Set.of("ACCEPTED", "REJECTED", "UNKNOWN").contains(status)
                || ("ACCEPTED".equals(status)
                        ? orderNumber == null || !orderNumber.matches("[0-9]{1,20}") || orderNumber.matches("0+")
                        : orderNumber != null)
                || (failureCode != null
                        && (!"REJECTED".equals(status) || !failureCode.matches("[A-Z][A-Z0-9_]{0,79}")))) {
            throw new IllegalArgumentException("Invalid order submission result");
        }
        if (complete(memberId, accountId, draftId, status, orderNumber, now.truncatedTo(ChronoUnit.MICROS), failureCode)
                        == 1
                && recordResult(draftId, status) != 1) {
            throw new IllegalStateException("Missing execution result event");
        }
        return find(memberId, accountId, draftId).orElseThrow();
    }

    // 서로 다른 서버의 시계가 어긋나도 결과는 선점보다 최소 1마이크로초 뒤에 기록한다.
    @Modifying
    @Query(
            value =
                    """
            UPDATE order_executions SET status = ?4, order_number = ?5,
                updated_at = GREATEST(TIMESTAMPADD(MICROSECOND, 1, updated_at), CAST(?6 AS DATETIME(6))),
                failure_code = ?7
            WHERE member_id = ?1 AND account_id = ?2 AND draft_id = ?3 AND status = 'SUBMITTING'
            """,
            nativeQuery = true)
    int complete(
            String memberId,
            String accountId,
            String draftId,
            String status,
            String orderNumber,
            Instant now,
            String failureCode);

    @Modifying
    @Query(
            value =
                    """
            INSERT INTO order_execution_outbox (draft_id, status, occurred_at, claim_token)
            SELECT draft_id, status, updated_at, claim_token FROM order_executions WHERE draft_id = ?1 AND status = ?2
            """,
            nativeQuery = true)
    int recordResult(String draftId, String status);
}
