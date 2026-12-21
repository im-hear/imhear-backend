package com.imhear.backend.domain.order.service;

import static com.imhear.backend.domain.order.exception.OrderError.*;

import com.imhear.backend.domain.account.dto.PaperReceipt;
import com.imhear.backend.domain.account.exception.AccountError;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.dto.PasskeyResponses;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.service.OrderPasskeyService;
import com.imhear.backend.domain.order.dto.Execution;
import com.imhear.backend.domain.order.dto.OrderDraft;
import com.imhear.backend.domain.order.repository.ExecutionStore;
import com.imhear.backend.global.error.BusinessException;
import java.time.Clock;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class PaperOrderService {
    // 동일 JVM의 동시 재전송이 같은 일회 인증을 여러 번 소비하지 않게 한다.
    // 다중 인스턴스에서 주문 전송 권한을 결정하는 기준은 MySQL 선점 커밋이다.
    private final ReentrantLock[] approvalLocks =
            Stream.generate(ReentrantLock::new).limit(256).toArray(ReentrantLock[]::new);
    private final OrderService drafts;
    private final AccountService accounts;
    private final Optional<OrderPasskeyService> passkeys;
    private final Optional<ExecutionStore> executions;
    private final Clock clock;
    private final boolean enabled;

    public PaperOrderService(
            OrderService drafts,
            AccountService accounts,
            Optional<OrderPasskeyService> passkeys,
            Optional<ExecutionStore> executions,
            Clock clock,
            @Value("${order.paper-enabled:false}") boolean enabled) {
        this.drafts = drafts;
        this.accounts = accounts;
        this.passkeys = passkeys;
        this.executions = executions;
        this.clock = clock;
        this.enabled = enabled;
    }

    public PasskeyResponses.Options options(MemberIdentity user, String account, String draftId) {
        var member = user.memberId();
        var draft = drafts.get(member, account, draftId);
        if (store().find(member, account, draft.draftId()).isPresent()) throw new BusinessException(ALREADY_CLAIMED);
        return verifier(user).options(member, user.sessionId(), action(draft));
    }

    public Execution result(MemberIdentity user, String account, String draftId) {
        return prior(user, account, OrderService.uuid(draftId))
                .orElseThrow(() -> new BusinessException(EXECUTION_NOT_FOUND));
    }

    public Optional<Execution> pending(MemberIdentity user, String account) {
        accounts.requireOwner(user.memberId(), account);
        return store().pending(user.memberId(), account);
    }

    private Optional<Execution> prior(MemberIdentity user, String account, String id) {
        accounts.requireOwner(user.memberId(), account);
        return store().find(user.memberId(), account, id);
    }

    public Execution execute(
            MemberIdentity user,
            String account,
            String draftId,
            String requestKey,
            String ceremonyId,
            JsonNode credential) {
        var member = user.memberId();
        var id = OrderService.uuid(draftId);
        var key = OrderService.uuid(requestKey);
        accounts.requireOwner(member, account);
        var storage = store();
        var lock = approvalLocks[Math.floorMod(id.hashCode(), approvalLocks.length)];
        OrderDraft draft;
        lock.lock();
        try {
            // 소유권 확인 뒤 기존 결과부터 조회한다. 만료된 초안이나 소비한 패스키도 재전송을 일으키지 않는다.
            var previous = storage.replay(member, account, id, key);
            if (previous.isPresent()) return replay(previous.get());
            draft = drafts.get(member, account, id);
            try {
                verifier(user).verify(member, user.sessionId(), action(draft), ceremonyId, credential);
            } catch (BusinessException error) {
                // 다른 인스턴스에서 동일 서명의 검증과 선점을 먼저 마친 경우에만 그 결과를 사용한다.
                if (!MemberError.PASSKEY_FLOW_EXPIRED.code().equals(error.code())) throw error;
                return replay(storage.replay(member, account, id, key).orElseThrow(() -> error));
            }
            var now = clock.instant();
            if (!now.isBefore(draft.expiresAt())) throw new BusinessException(DRAFT_EXPIRED);
            if (!storage.claim(member, account, id, key, now)) {
                return replay(storage.replay(member, account, id, key)
                        .orElseThrow(() -> new BusinessException(ACCOUNT_BUSY)));
            }
        } finally {
            lock.unlock();
        }
        // 증권사 호출 중에는 JVM 잠금이나 DB 트랜잭션을 유지하지 않는다.
        var results = new ExecutionResults(storage, clock);
        PaperReceipt receipt;
        try {
            receipt = accounts.submitPaper(
                    member,
                    account,
                    draft.symbol(),
                    "BUY".equals(draft.side()),
                    draft.limitPrice(),
                    draft.quantity(),
                    draft.expiresAt());
        } catch (BusinessException beforeDispatch) {
            // 어댑터의 전송 전 거절만 코드로 보관한다. 외부 메시지는 저장하지 않는다.
            if (Arrays.stream(AccountError.values())
                    .anyMatch(error -> error.code().equals(beforeDispatch.code()))) {
                var code = AccountError.PROVIDER_UNAVAILABLE.code().equals(beforeDispatch.code())
                        ? PREFLIGHT_UNAVAILABLE.code()
                        : beforeDispatch.code();
                return replay(results.save(member, account, id, "REJECTED", null, code));
            }
            return results.save(member, account, id, "UNKNOWN", null, null);
        } catch (RuntimeException uncertain) {
            return results.save(member, account, id, "UNKNOWN", null, null);
        }
        if (receipt == null) return results.save(member, account, id, "UNKNOWN", null, null);
        return results.save(member, account, id, receipt.status(), receipt.orderNumber(), null);
    }

    // 결과 조회는 기록을 그대로 보여 주고, 제출 재시도는 최초의 업무 오류도 동일하게 반환한다.
    private static Execution replay(Execution row) {
        if (row.failureCode() == null) return row;
        // V7에서 저장한 계좌 조회 오류도 실행에서는 자동 재시도를 허용하지 않는다.
        if (PREFLIGHT_UNAVAILABLE.code().equals(row.failureCode())
                || AccountError.PROVIDER_UNAVAILABLE.code().equals(row.failureCode()))
            throw new BusinessException(PREFLIGHT_UNAVAILABLE);
        var reason = Arrays.stream(AccountError.values())
                .filter(e -> e.code().equals(row.failureCode()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(RESULT_UNCONFIRMED));
        throw new BusinessException(reason);
    }

    private ExecutionStore store() {
        return executions.orElseThrow(() -> new BusinessException(STORE_UNAVAILABLE));
    }

    private OrderPasskeyService verifier(MemberIdentity user) {
        if (!enabled) throw new BusinessException(EXECUTION_DISABLED);
        if (user.sessionId() == null || user.sessionId().isBlank()) throw new BusinessException(INVALID_INPUT);
        return passkeys.orElseThrow(() -> new BusinessException(STORE_UNAVAILABLE));
    }

    // 모든 값은 서버가 검증하고 저장한 불변 초안에서만 읽는다.
    private static String action(OrderDraft d) {
        return String.join(
                "|",
                "PAPER_SUBMIT",
                d.accountId(),
                d.draftId(),
                Integer.toString(d.version()),
                d.symbol(),
                d.side(),
                d.orderType(),
                d.limitPrice() == null ? "-" : d.limitPrice(),
                d.quantity(),
                d.referencePrice(),
                d.estimatedAmount(),
                d.createdAt().toString(),
                d.expiresAt().toString());
    }
}
