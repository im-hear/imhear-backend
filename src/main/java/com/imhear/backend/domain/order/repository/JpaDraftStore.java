package com.imhear.backend.domain.order.repository;

import com.imhear.backend.domain.order.domain.OrderDraftEntity;
import com.imhear.backend.domain.order.dto.OrderDraft;
import com.imhear.backend.domain.order.exception.OrderError;
import com.imhear.backend.global.error.BusinessException;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Transactional(transactionManager = "memberTransactionManager", readOnly = true)
public interface JpaDraftStore extends Repository<OrderDraftEntity, String>, DraftStore {
    Optional<OrderDraftEntity> findByMemberIdAndAccountIdAndRequestKey(String memberId, String accountId, String key);

    Optional<OrderDraftEntity> findByMemberIdAndAccountIdAndDraftId(String memberId, String accountId, String draftId);

    @Override
    default Optional<OrderDraft> findByKey(String memberId, String accountId, String key) {
        return findByMemberIdAndAccountIdAndRequestKey(memberId, accountId, key).map(JpaDraftStore::snapshot);
    }

    @Override
    default Optional<OrderDraft> findById(String memberId, String accountId, String draftId) {
        return findByMemberIdAndAccountIdAndDraftId(memberId, accountId, draftId)
                .map(JpaDraftStore::snapshot);
    }

    // 고유 키 경합에서 먼저 저장된 내용과 만료 시각을 유지하고, 동일 트랜잭션에서 승자의 초안을 읽는다.
    @Override
    @Transactional(transactionManager = "memberTransactionManager", isolation = Isolation.READ_COMMITTED)
    default OrderDraft saveOrGet(String memberId, String key, OrderDraft draft) {
        insertOnce(memberId, key, draft);
        return findByKey(memberId, draft.accountId(), key)
                .orElseThrow(() -> new BusinessException(OrderError.DRAFT_STORAGE_INCONSISTENT));
    }

    @Modifying
    @Query(
            value =
                    """
            INSERT INTO order_drafts
              (draft_id, member_id, account_id, request_key, symbol, side, order_type,
               limit_price, quantity, reference_price, estimated_amount, created_at, expires_at)
            VALUES
              (:#{#d.draftId()}, :memberId, :#{#d.accountId()}, :requestKey, :#{#d.symbol()},
               :#{#d.side()}, :#{#d.orderType()}, :#{#d.limitPrice()}, :#{#d.quantity()},
               :#{#d.referencePrice()}, :#{#d.estimatedAmount()}, :#{#d.createdAt()}, :#{#d.expiresAt()})
            ON DUPLICATE KEY UPDATE draft_id = draft_id
            """,
            nativeQuery = true)
    void insertOnce(@Param("memberId") String memberId, @Param("requestKey") String key, @Param("d") OrderDraft draft);

    private static OrderDraft snapshot(OrderDraftEntity row) {
        return new OrderDraft(
                row.draftId(),
                row.accountId(),
                row.symbol(),
                row.side(),
                row.orderType(),
                row.limitPrice() == null ? null : row.limitPrice().toString(),
                Long.toString(row.quantity()),
                Long.toString(row.referencePrice()),
                row.estimatedAmount().toPlainString(),
                row.createdAt(),
                row.expiresAt());
    }
}
