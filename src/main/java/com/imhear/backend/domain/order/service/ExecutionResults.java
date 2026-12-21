package com.imhear.backend.domain.order.service;

import static com.imhear.backend.domain.order.exception.OrderError.RESULT_UNCONFIRMED;

import com.imhear.backend.domain.order.dto.Execution;
import com.imhear.backend.domain.order.repository.ExecutionStore;
import com.imhear.backend.global.error.BusinessException;
import com.imhear.backend.global.error.DatabaseFailures;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;

/** 외부 주문을 호출할 권한 없이 이미 받은 응답의 로컬 확정만 처리한다. */
final class ExecutionResults {
    private final ExecutionStore store;
    private final Clock clock;

    ExecutionResults(ExecutionStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    Execution save(String member, String account, String id, String status, String number, String failureCode) {
        var observedAt = clock.instant();
        for (int attempt = 0; ; attempt++) {
            try {
                return checked(
                        store.finish(member, account, id, status, number, observedAt, failureCode),
                        status,
                        number,
                        failureCode);
            } catch (DataAccessException | TransactionException failed) {
                // COMMIT 응답만 유실됐을 수 있다. 이미 확정된 결과를 덮어쓰지 않는다.
                Execution persisted;
                try {
                    persisted = store.find(member, account, id)
                            .orElseThrow(() -> new BusinessException(RESULT_UNCONFIRMED));
                } catch (DataAccessException | TransactionException unavailable) {
                    throw new BusinessException(RESULT_UNCONFIRMED, unavailable);
                }
                if (!"SUBMITTING".equals(persisted.status())) return checked(persisted, status, number, failureCode);
                if (attempt != 0 || !(failed instanceof DataAccessException db) || !DatabaseFailures.isTemporary(db)) {
                    throw new BusinessException(RESULT_UNCONFIRMED, failed);
                }
                // DB 대기열 경합을 줄인다. 트랜잭션 밖에서 1회만 대기한다.
                try {
                    Thread.sleep(ThreadLocalRandom.current().nextLong(20, 61));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new BusinessException(RESULT_UNCONFIRMED, interrupted);
                }
            }
        }
    }

    private static Execution checked(Execution saved, String status, String number, String failureCode) {
        if (!status.equals(saved.status())
                || !Objects.equals(number, saved.orderNumber())
                || !Objects.equals(failureCode, saved.failureCode())) throw new BusinessException(RESULT_UNCONFIRMED);
        return saved;
    }
}
