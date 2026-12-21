package com.imhear.backend.domain.order.repository;

import com.imhear.backend.domain.order.domain.ExecutionEntity;
import com.imhear.backend.domain.order.dto.Execution;
import com.imhear.backend.domain.order.exception.OrderError;
import com.imhear.backend.global.error.BusinessException;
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

    // 아직 없는 요청 키는 행 잠금이 불가능하다. 회원 PK를 먼저 잠가 같은 회원의 짧은
    // 키 확인·연결 트랜잭션만 직렬화한다. 인증과 외부 주문은 잠금 밖에서 처리한다.
    @Query(value = "SELECT id FROM members WHERE id = ?1 FOR UPDATE", nativeQuery = true)
    Optional<String> lockOwner(String memberId);

    @Query(
            value =
                    """
            SELECT CASE WHEN account_id = ?2 AND draft_id = ?3 THEN 1 ELSE 0 END
            FROM order_execution_keys WHERE member_id = ?1 AND request_key = ?4
            """,
            nativeQuery = true)
    Optional<Integer> keyMatch(String memberId, String accountId, String draftId, String key);

    private boolean bound(String memberId, String accountId, String draftId, String key) {
        var match = keyMatch(memberId, accountId, draftId, key);
        if (match.isPresent() && match.get() == 0) throw new BusinessException(OrderError.IDEMPOTENCY_CONFLICT);
        return match.isPresent();
    }

    @Modifying
    @Query(
            value =
                    """
            INSERT INTO order_execution_keys (member_id, account_id, draft_id, request_key)
            VALUES (?1, ?2, ?3, ?4)
            """,
            nativeQuery = true)
    void bindKey(String memberId, String accountId, String draftId, String key);

    @Override
    @Transactional(
            transactionManager = "memberTransactionManager",
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    default Optional<Execution> replay(String memberId, String accountId, String draftId, String key) {
        if (lockOwner(memberId).isEmpty()) return Optional.empty();
        boolean existingKey = bound(memberId, accountId, draftId, key);
        var result = find(memberId, accountId, draftId);
        if (!existingKey && result.isPresent()) bindKey(memberId, accountId, draftId, key);
        return result;
    }

    // DB 커밋이 성공한 호출자만 증권사에 전송한다. SUBMITTING과 UNKNOWN은 계좌별 후속 전송을 막는다.
    @Override
    @Transactional(
            transactionManager = "memberTransactionManager",
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    default boolean claim(String memberId, String accountId, String draftId, String key, Instant now) {
        if (lockOwner(memberId).isEmpty() || bound(memberId, accountId, draftId, key)) return false;
        var token = UUID.randomUUID().toString();
        insertClaim(memberId, accountId, draftId, now.truncatedTo(ChronoUnit.MICROS), token);
        // JDBC의 중복 키 갱신 건수는 연결 옵션에 따라 달라지므로 토큰으로 최초 삽입을 확인한다.
        if (recordClaim(draftId, token) != 1) return false;
        bindKey(memberId, accountId, draftId, key);
        return true;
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
        if (status == null
                || !Set.of("ACCEPTED", "REJECTED", "UNKNOWN").contains(status)
                || ("ACCEPTED".equals(status)
                        ? orderNumber == null || !orderNumber.matches("[0-9]{1,20}") || orderNumber.matches("0+")
                        : orderNumber != null)
                || (failureCode != null
                        && (!"REJECTED".equals(status) || !failureCode.matches("[A-Z][A-Z0-9_]{0,79}")))) {
            throw new BusinessException(OrderError.RESULT_UNCONFIRMED);
        }
        if (complete(memberId, accountId, draftId, status, orderNumber, now.truncatedTo(ChronoUnit.MICROS), failureCode)
                        == 1
                && recordResult(draftId, status) != 1) {
            throw new BusinessException(OrderError.RESULT_UNCONFIRMED);
        }
        return find(memberId, accountId, draftId)
                .orElseThrow(() -> new BusinessException(OrderError.RESULT_UNCONFIRMED));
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
