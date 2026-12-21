package com.imhear.backend.domain.order.repository;

import com.imhear.backend.domain.order.dto.Execution;
import java.time.Instant;
import java.util.Optional;

public interface ExecutionStore {
    Optional<Execution> find(String memberId, String accountId, String draftId);

    boolean claim(String memberId, String accountId, String draftId, Instant now);

    Execution finish(String memberId, String accountId, String draftId, String status, String orderNumber, Instant now);
}
