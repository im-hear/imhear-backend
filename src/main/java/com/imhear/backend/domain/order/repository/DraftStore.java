package com.imhear.backend.domain.order.repository;

import com.imhear.backend.domain.order.dto.OrderDraft;
import java.util.Optional;

public interface DraftStore {
    Optional<OrderDraft> findByKey(String memberId, String accountId, String key);

    Optional<OrderDraft> findById(String memberId, String accountId, String draftId);

    OrderDraft saveOrGet(String memberId, String key, OrderDraft draft);
}
