package com.imhear.backend.domain.order.service;

import static com.imhear.backend.domain.order.exception.OrderError.*;

import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.order.dto.*;
import com.imhear.backend.domain.order.repository.DraftStore;
import com.imhear.backend.global.error.BusinessException;
import java.math.BigInteger;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public class OrderService {
    private final AccountService accounts;
    private final Optional<DraftStore> drafts;
    private final Clock clock;
    private final Duration ttl;

    public OrderService(AccountService accounts, Optional<DraftStore> drafts, Clock clock, Duration ttl) {
        if (ttl.compareTo(Duration.ofSeconds(1)) < 0 || ttl.compareTo(Duration.ofHours(1)) > 0)
            throw new IllegalArgumentException("Draft TTL must be between one second and one hour");
        this.accounts = accounts;
        this.drafts = drafts;
        this.clock = clock;
        this.ttl = ttl;
    }

    public OrderCapacity capacity(String memberId, String accountId, OrderTerms terms) {
        validate(terms);
        var limits = accounts.tradingLimits(
                memberId, accountId, terms.symbol(), "BUY".equals(terms.side()), terms.limitPrice());
        return new OrderCapacity(
                accountId,
                terms.symbol(),
                terms.side(),
                terms.orderType(),
                terms.limitPrice(),
                limits.referencePrice(),
                limits.availableAmount(),
                limits.availableQuantity(),
                clock.instant());
    }

    // 시세와 한도는 생성 시 다시 읽는다. 외부 I/O 중 DB 트랜잭션이나 자산 잠금을 유지하지 않는다.
    public OrderDraft create(String memberId, String accountId, String key, OrderTerms terms, String quantity) {
        validate(terms);
        if (!positive(quantity)) throw new BusinessException(INVALID_INPUT);
        String requestKey = uuid(key);
        accounts.requireOwner(memberId, accountId);
        var store = store();
        var existing = store.findByKey(memberId, accountId, requestKey);
        if (existing.isPresent()) return replay(existing.get(), terms, quantity);

        var capacity = capacity(memberId, accountId, terms);
        var units = new BigInteger(quantity);
        var estimate = units.multiply(new BigInteger(capacity.referencePrice()));
        if (units.compareTo(new BigInteger(capacity.availableQuantity())) > 0
                || estimate.compareTo(new BigInteger(capacity.availableAmount())) > 0)
            throw new BusinessException(CAPACITY_EXCEEDED);
        var now = capacity.fetchedAt().truncatedTo(ChronoUnit.MICROS);
        var draft = new OrderDraft(
                UUID.randomUUID().toString(),
                accountId,
                terms.symbol(),
                terms.side(),
                terms.orderType(),
                terms.limitPrice(),
                quantity,
                capacity.referencePrice(),
                estimate.toString(),
                now,
                now.plus(ttl).truncatedTo(ChronoUnit.MICROS));
        return replay(store.saveOrGet(memberId, requestKey, draft), terms, quantity);
    }

    public OrderDraft get(String memberId, String accountId, String draftId) {
        accounts.requireOwner(memberId, accountId);
        return active(store().findById(memberId, accountId, uuid(draftId))
                .orElseThrow(() -> new BusinessException(DRAFT_NOT_FOUND)));
    }

    private DraftStore store() {
        return drafts.orElseThrow(() -> new BusinessException(STORE_UNAVAILABLE));
    }

    private OrderDraft replay(OrderDraft saved, OrderTerms terms, String quantity) {
        if (!saved.symbol().equals(terms.symbol())
                || !saved.side().equals(terms.side())
                || !saved.orderType().equals(terms.orderType())
                || !Objects.equals(saved.limitPrice(), terms.limitPrice())
                || !saved.quantity().equals(quantity)) throw new BusinessException(IDEMPOTENCY_CONFLICT);
        return active(saved);
    }

    private OrderDraft active(OrderDraft draft) {
        if (!clock.instant().isBefore(draft.expiresAt())) throw new BusinessException(DRAFT_EXPIRED);
        return draft;
    }

    private static void validate(OrderTerms t) {
        if (t == null
                || t.symbol() == null
                || !t.symbol().matches("[0-9]{6}")
                || !("BUY".equals(t.side()) || "SELL".equals(t.side()))
                || !(("LIMIT".equals(t.orderType()) && positive(t.limitPrice()))
                        || ("MARKET".equals(t.orderType()) && t.limitPrice() == null)))
            throw new BusinessException(INVALID_INPUT);
    }

    private static boolean positive(String value) {
        return value != null && value.matches("[1-9][0-9]{0,11}");
    }

    private static String uuid(String raw) {
        if (raw == null || !raw.matches("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}"))
            throw new BusinessException(INVALID_INPUT);
        return UUID.fromString(raw).toString();
    }
}
