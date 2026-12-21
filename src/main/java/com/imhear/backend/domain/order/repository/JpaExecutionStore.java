package com.imhear.backend.domain.order.repository;

import com.imhear.backend.domain.order.domain.ExecutionEntity;
import com.imhear.backend.domain.order.dto.Execution;
import java.time.Instant;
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
            select new com.imhear.backend.domain.order.dto.Execution(e.draftId, e.status, e.orderNumber, e.updatedAt)
            from ExecutionEntity e where e.memberId = ?1 and e.accountId = ?2 and e.draftId = ?3
            """)
    Optional<Execution> find(String memberId, String accountId, String draftId);

    // DB 커밋이 성공한 호출자만 증권사에 전송한다. SUBMITTING과 UNKNOWN은 계좌별 후속 전송을 막는다.
    @Override
    @Transactional(
            transactionManager = "memberTransactionManager",
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    default boolean claim(String memberId, String accountId, String draftId, Instant now) {
        var token = UUID.randomUUID().toString();
        insertClaim(memberId, accountId, draftId, now, token);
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
            INSERT INTO order_execution_outbox (draft_id, status, occurred_at)
            SELECT draft_id, status, updated_at FROM order_executions WHERE draft_id = ?1 AND claim_token = ?2
            """,
            nativeQuery = true)
    int recordClaim(String draftId, String token);

    @Override
    @Transactional(
            transactionManager = "memberTransactionManager",
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED)
    default Execution finish(
            String memberId, String accountId, String draftId, String status, String orderNumber, Instant now) {
        if (!Set.of("ACCEPTED", "REJECTED", "UNKNOWN").contains(status)
                || ("ACCEPTED".equals(status) ? orderNumber == null || orderNumber.isBlank() : orderNumber != null)) {
            throw new IllegalArgumentException("Invalid order submission result");
        }
        if (complete(memberId, accountId, draftId, status, orderNumber, now) == 1) {
            recordResult(draftId, status, now);
        }
        return find(memberId, accountId, draftId).orElseThrow();
    }

    @Modifying
    @Query(
            """
            update ExecutionEntity e set e.status = ?4, e.orderNumber = ?5, e.updatedAt = ?6
            where e.memberId = ?1 and e.accountId = ?2 and e.draftId = ?3 and e.status = 'SUBMITTING'
            """)
    int complete(String memberId, String accountId, String draftId, String status, String orderNumber, Instant now);

    @Modifying
    @Query(
            value = "INSERT INTO order_execution_outbox (draft_id, status, occurred_at) VALUES (?1, ?2, ?3)",
            nativeQuery = true)
    void recordResult(String draftId, String status, Instant now);
}
