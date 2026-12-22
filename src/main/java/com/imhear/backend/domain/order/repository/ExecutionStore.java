package com.imhear.backend.domain.order.repository;

import com.imhear.backend.domain.order.dto.Execution;
import java.time.Instant;
import java.util.Optional;

public interface ExecutionStore {
    Optional<Execution> find(String memberId, String accountId, String draftId);

    Optional<Execution> pending(String memberId, String accountId);

    Optional<Execution> replay(String memberId, String accountId, String draftId, String key);

    boolean claim(String memberId, String accountId, String draftId, String key, Instant now);

    default Execution finish(
            String memberId, String accountId, String draftId, String status, String orderNumber, Instant now) {
        return finish(memberId, accountId, draftId, status, orderNumber, now, null);
    }

    Execution finish(
            String memberId,
            String accountId,
            String draftId,
            String status,
            String orderNumber,
            Instant now,
            String failureCode);
}
