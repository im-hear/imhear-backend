package com.imhear.backend.domain.order.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.account.dto.TradingLimits;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.order.dto.*;
import com.imhear.backend.domain.order.exception.OrderError;
import com.imhear.backend.domain.order.repository.DraftStore;
import com.imhear.backend.global.error.BusinessException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class OrderServiceTests {
    private final AccountService accounts = mock(AccountService.class);
    private final DraftStore store = mock(DraftStore.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-21T00:01:02Z"), ZoneOffset.UTC);
    private final Duration ttl = Duration.ofMinutes(5);
    private final OrderService service = new OrderService(accounts, Optional.of(store), clock, ttl);
    private final String key = UUID.randomUUID().toString();
    private final OrderTerms terms = new OrderTerms("005930", "BUY", "LIMIT", "70000");

    private void limits(String amount, String quantity) {
        when(accounts.tradingLimits("m", "a", "005930", true, "70000"))
                .thenReturn(new TradingLimits("70000", amount, quantity));
    }

    private OrderDraft create() {
        limits("140000", "2");
        when(store.saveOrGet(eq("m"), eq(key), any())).thenAnswer(i -> i.getArgument(2));
        var draft = service.create("m", "a", key, terms, "2");
        when(store.findByKey("m", "a", key)).thenReturn(Optional.of(draft));
        when(store.findById("m", "a", draft.draftId())).thenReturn(Optional.of(draft));
        return draft;
    }

    @Test
    void exactCapacityAndReplay() {
        var draft = create();
        assertEquals("140000", draft.estimatedAmount());
        assertEquals(clock.instant().plus(ttl), draft.expiresAt());
        assertEquals(draft, service.get("m", "a", draft.draftId()));
        assertEquals(draft, service.create("m", "a", key.toUpperCase(Locale.ROOT), terms, "2"));
        rejects(OrderError.IDEMPOTENCY_CONFLICT, () -> service.create("m", "a", key, terms, "1"));
        verify(accounts).tradingLimits("m", "a", "005930", true, "70000");
        verify(store).saveOrGet(eq("m"), eq(key), any());
    }

    @Test
    void expiryIncludesBoundary() {
        var draft = create();
        var later = new OrderService(accounts, Optional.of(store), Clock.offset(clock, ttl), ttl);
        rejects(OrderError.DRAFT_EXPIRED, () -> later.get("m", "a", draft.draftId()));
        rejects(OrderError.DRAFT_EXPIRED, () -> later.create("m", "a", key, terms, "2"));
    }

    @Test
    void checksBothLimitsAgain() {
        limits("140000", "2");
        assertEquals("2", service.capacity("m", "a", terms).availableQuantity());
        limits("139999", "2");
        rejects(OrderError.CAPACITY_EXCEEDED, () -> service.create("m", "a", key, terms, "2"));
        limits("140000", "0");
        rejects(OrderError.CAPACITY_EXCEEDED, () -> service.create("m", "a", key, terms, "1"));
        verify(store, never()).saveOrGet(any(), any(), any());
    }

    @Test
    void ownerCheckedBeforeStorage() {
        var reader = mock(com.imhear.backend.domain.account.repository.AccountReader.class);
        var other = new AccountService(List.of(new AccountService.Connection("other", "a", reader)), clock);
        var unauthorized = new OrderService(other, Optional.of(store), clock, ttl);
        assertThrows(BusinessException.class, () -> unauthorized.capacity("m", "a", terms));
        assertThrows(BusinessException.class, () -> unauthorized.create("m", "a", key, terms, "1"));
        assertThrows(BusinessException.class, () -> unauthorized.get("m", "a", key));
        verifyNoInteractions(reader, store);
    }

    @Test
    void rejectsInvalidTermsBeforeExternalCalls() {
        for (String q : List.of("0", "-1", "1.0", "01", "1000000000000", " 1")) {
            rejects(OrderError.INVALID_INPUT, () -> service.create("m", "a", key, terms, q));
        }
        for (var t : List.of(
                new OrderTerms("005930", "BUY", "LIMIT", null),
                new OrderTerms("005930", "SELL", "MARKET", "1"),
                new OrderTerms("005930", "BUY", "LIMIT", "0"),
                new OrderTerms("005930", "X", "MARKET", null),
                new OrderTerms("00593", "SELL", "MARKET", null))) {
            rejects(OrderError.INVALID_INPUT, () -> service.capacity("m", "a", t));
        }
        rejects(OrderError.INVALID_INPUT, () -> service.create("m", "a", "bad", terms, "1"));
        verifyNoInteractions(accounts, store);
    }

    private void rejects(OrderError error, Runnable action) {
        assertEquals(
                error.code(), assertThrows(BusinessException.class, action::run).code());
    }
}
