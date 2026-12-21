package com.imhear.backend.domain.order.service;

import static com.imhear.backend.domain.order.exception.OrderError.*;

import com.imhear.backend.domain.account.dto.PaperReceipt;
import com.imhear.backend.domain.account.exception.AccountError;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.dto.PasskeyResponses;
import com.imhear.backend.domain.member.service.OrderPasskeyService;
import com.imhear.backend.domain.order.dto.Execution;
import com.imhear.backend.domain.order.dto.OrderDraft;
import com.imhear.backend.domain.order.repository.ExecutionStore;
import com.imhear.backend.global.error.BusinessException;
import java.time.Clock;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class PaperOrderService {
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
            MemberIdentity user, String account, String draftId, String ceremonyId, JsonNode credential) {
        var member = user.memberId();
        var id = OrderService.uuid(draftId);
        // 초안 자체가 멱등 키다. 재요청은 만료 이후에도 본인 실행 기록만 반환한다.
        var previous = prior(user, account, id);
        if (previous.isPresent()) return replay(previous.get());
        var draft = drafts.get(member, account, id);
        verifier(user).verify(member, user.sessionId(), action(draft), ceremonyId, credential);
        var now = clock.instant();
        if (!now.isBefore(draft.expiresAt())) throw new BusinessException(DRAFT_EXPIRED);
        var storage = store();
        if (!storage.claim(member, account, id, now)) {
            return replay(storage.find(member, account, id).orElseThrow(() -> new BusinessException(ACCOUNT_BUSY)));
        }

        // 전송 전 선점이 커밋된다. 결과 저장 실패도 자동 재전송의 근거가 되지 않는다.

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
                return replay(results.save(member, account, id, "REJECTED", null, beforeDispatch.code()));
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
