package com.imhear.backend.domain.order.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.account.dto.PaperReceipt;
import com.imhear.backend.domain.account.exception.AccountError;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.service.OrderPasskeyService;
import com.imhear.backend.domain.order.dto.*;
import com.imhear.backend.domain.order.repository.ExecutionStore;
import com.imhear.backend.global.error.BusinessException;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PaperOrderServiceTests {
    private final OrderService drafts = mock(OrderService.class);
    private final AccountService accounts = mock(AccountService.class);
    private final OrderPasskeyService auth = mock(OrderPasskeyService.class);
    private final ExecutionStore store = mock(ExecutionStore.class);
    private final Instant now = Instant.parse("2026-01-01T00:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final PaperOrderService service =
            new PaperOrderService(drafts, accounts, Optional.of(auth), Optional.of(store), clock, true);
    private final MemberIdentity owner = new MemberIdentity("m", "sid");
    private final String key = UUID.randomUUID().toString();
    private final String id = UUID.randomUUID().toString();
    private final JsonNode proof = JsonMapper.builder().build().createObjectNode();
    private final Instant end = now.plusSeconds(60);

    private void givenDraft(Instant expires) {
        when(drafts.get("m", "a", id))
                .thenReturn(
                        new OrderDraft(id, "a", "005930", "BUY", "LIMIT", "2000", "1", "2000", "2000", now, expires));
    }

    private Execution submit() {
        return service.execute(owner, "a", id, key, "challenge", proof);
    }

    private void noTransmission() {
        verify(accounts, never()).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    private Execution outcome(String status, String number) {
        var row = new Execution(id, status, number, now);
        when(store.finish("m", "a", id, status, number, now, null)).thenReturn(row);
        return row;
    }

    @Test
    void bindsOptionsAndProofToSameServerSnapshotAndSendsOnce() {
        givenDraft(end);
        when(store.claim("m", "a", id, key, now)).thenReturn(true);
        when(accounts.submitPaper("m", "a", "005930", true, "2000", "1", end))
                .thenReturn(new PaperReceipt("ACCEPTED", "001"));
        var result = outcome("ACCEPTED", "001");
        service.options(owner, "a", id);
        assertEquals(result, submit());
        when(store.replay("m", "a", id, key)).thenReturn(Optional.of(result));
        when(store.find("m", "a", id)).thenReturn(Optional.of(result));
        assertEquals(result, submit());
        assertEquals(result, service.result(owner, "a", id));
        var calls = inOrder(auth, store, accounts);
        var binding = "PAPER_SUBMIT|a|" + id + "|1|005930|BUY|LIMIT|2000|1|2000|2000|" + now + "|" + end;
        calls.verify(auth).options("m", "sid", binding);
        calls.verify(auth).verify("m", "sid", binding, "challenge", proof);
        calls.verify(store).claim("m", "a", id, key, now);
        calls.verify(accounts).submitPaper("m", "a", "005930", true, "2000", "1", end);
        calls.verify(store).finish("m", "a", id, "ACCEPTED", "001", now, null);
        verify(accounts, times(1)).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    @Test
    void expiredAfterVerificationOrInvalidProofNeverClaims() {
        givenDraft(now);
        assertEquals(
                "ORDER_DRAFT_EXPIRED",
                assertThrows(BusinessException.class, this::submit).code());
        givenDraft(end);
        doThrow(new BusinessException(AccountError.NOT_FOUND)).when(auth).verify(any(), any(), any(), any(), any());
        assertThrows(BusinessException.class, this::submit);
        verify(store, never()).claim(any(), any(), any(), any(), any());
        noTransmission();
    }

    @Test
    void anotherDraftHoldsAccount() {
        givenDraft(end);
        assertEquals(
                "ORDER_ACCOUNT_BUSY",
                assertThrows(BusinessException.class, this::submit).code());
        noTransmission();
    }

    @Test
    void notOwnerCannotReadOrReplay() {
        doThrow(new BusinessException(AccountError.NOT_FOUND)).when(accounts).requireOwner("m", "a");
        assertThrows(BusinessException.class, this::submit);
        assertThrows(BusinessException.class, () -> service.result(owner, "a", id));
        verifyNoInteractions(store, auth);
        noTransmission();
    }

    @Test
    void featureOffPreventsApproval() {
        givenDraft(end);
        var off = new PaperOrderService(drafts, accounts, Optional.of(auth), Optional.of(store), clock, false);
        assertEquals(
                "ORDER_EXECUTION_DISABLED",
                assertThrows(BusinessException.class, () -> off.execute(owner, "a", id, key, "challenge", proof))
                        .code());
        verifyNoInteractions(auth);
        noTransmission();
    }

    @Test
    void uncertainDispatchRemainsUnknown() {
        givenDraft(end);
        when(store.claim("m", "a", id, key, now)).thenReturn(true);
        when(accounts.submitPaper("m", "a", "005930", true, "2000", "1", end)).thenThrow(new IllegalStateException());
        var unknown = outcome("UNKNOWN", null);
        assertEquals(unknown, submit());
        when(store.replay("m", "a", id, key)).thenReturn(Optional.of(unknown));
        when(store.find("m", "a", id)).thenReturn(Optional.of(unknown));
        assertEquals(unknown, submit());
        verify(accounts).submitPaper("m", "a", "005930", true, "2000", "1", end);
    }

    @Test
    void confirmedPreflightFailureRecordsRejection() {
        givenDraft(end);
        when(store.claim("m", "a", id, key, now)).thenReturn(true);
        when(accounts.submitPaper("m", "a", "005930", true, "2000", "1", end))
                .thenThrow(new BusinessException(AccountError.CAPACITY_EXCEEDED));

        var code = AccountError.CAPACITY_EXCEEDED.code();
        var rejected = new Execution(id, "REJECTED", null, now, code);
        when(store.finish("m", "a", id, "REJECTED", null, now, code)).thenReturn(rejected);
        assertEquals(code, assertThrows(BusinessException.class, this::submit).code());
        when(store.replay("m", "a", id, key)).thenReturn(Optional.of(rejected));
        when(store.find("m", "a", id)).thenReturn(Optional.of(rejected));
        assertEquals(code, assertThrows(BusinessException.class, this::submit).code());
        assertEquals(rejected, service.result(owner, "a", id));
        verify(accounts).submitPaper("m", "a", "005930", true, "2000", "1", end);
    }

    @Test
    void normalizeKeyAndRejectConflictingUseBeforePasskey() {
        when(store.replay("m", "a", id, key))
                .thenThrow(new BusinessException(
                        com.imhear.backend.domain.order.exception.OrderError.IDEMPOTENCY_CONFLICT));
        assertEquals(
                "ORDER_IDEMPOTENCY_CONFLICT",
                assertThrows(
                                BusinessException.class,
                                () -> service.execute(owner, "a", id, key.toUpperCase(Locale.ROOT), "challenge", proof))
                        .code());
        verifyNoInteractions(auth, drafts);
        noTransmission();
    }

    @Test
    void replayAfterAnotherInstanceConsumedProof() {
        givenDraft(end);
        var row = new Execution(id, "SUBMITTING", null, now);
        when(store.replay("m", "a", id, key)).thenReturn(Optional.empty()).thenReturn(Optional.of(row));
        doThrow(new BusinessException(com.imhear.backend.domain.member.exception.MemberError.PASSKEY_FLOW_EXPIRED))
                .when(auth)
                .verify(any(), any(), any(), any(), any());
        assertEquals(row, submit());
        verify(store, never()).claim(any(), any(), any(), any(), any());
        noTransmission();
    }

    @Test
    void preflightErrorDoesNotInheritReadRetryPolicy() {
        givenDraft(end);
        when(store.claim("m", "a", id, key, now)).thenReturn(true);
        when(accounts.submitPaper("m", "a", "005930", true, "2000", "1", end))
                .thenThrow(new BusinessException(AccountError.PROVIDER_UNAVAILABLE));
        String code = "ORDER_PREFLIGHT_UNAVAILABLE";
        var failed = new Execution(id, "REJECTED", null, now, code);
        when(store.finish("m", "a", id, "REJECTED", null, now, code)).thenReturn(failed);
        assertEquals(code, assertThrows(BusinessException.class, this::submit).code());
        when(store.replay("m", "a", id, key))
                .thenReturn(Optional.of(failed))
                .thenReturn(Optional.of(
                        new Execution(id, "REJECTED", null, now, AccountError.PROVIDER_UNAVAILABLE.code())));
        assertEquals(code, assertThrows(BusinessException.class, this::submit).code());
        assertEquals(code, assertThrows(BusinessException.class, this::submit).code());
        verify(accounts).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    private Execution accepted() {
        givenDraft(end);
        when(store.claim("m", "a", id, key, now)).thenReturn(true);
        when(accounts.submitPaper("m", "a", "005930", true, "2000", "1", end))
                .thenReturn(new PaperReceipt("ACCEPTED", "001"));
        return new Execution(id, "ACCEPTED", "001", now);
    }

    @Test
    void commitAckLostReadsDurableReceiptWithoutSecondWrite() {
        var result = accepted();
        when(store.replay("m", "a", id, key)).thenReturn(Optional.empty()).thenReturn(Optional.of(result));
        when(store.find("m", "a", id)).thenReturn(Optional.of(result));
        when(store.finish("m", "a", id, "ACCEPTED", "001", now, null))
                .thenThrow(new org.springframework.transaction.TransactionSystemException("ack lost"));
        assertEquals(result, submit());
        assertEquals(result, submit());
        verify(store).finish("m", "a", id, "ACCEPTED", "001", now, null);
        verify(accounts).submitPaper("m", "a", "005930", true, "2000", "1", end);
    }

    @Test
    void rollbackRetriesOnlyLocalCompareAndSet() {
        var result = accepted();
        when(store.find("m", "a", id)).thenReturn(Optional.of(new Execution(id, "SUBMITTING", null, now)));
        when(store.finish("m", "a", id, "ACCEPTED", "001", now, null))
                .thenThrow(new org.springframework.dao.CannotAcquireLockException("deadlock"))
                .thenReturn(result);
        assertEquals(result, submit());
        verify(store, times(2)).finish("m", "a", id, "ACCEPTED", "001", now, null);
        verify(accounts).submitPaper("m", "a", "005930", true, "2000", "1", end);
    }

    @Test
    void lostReceiptAfterRestartKeepsClaimAndNeverResends() {
        accepted();
        var pending = new Execution(id, "SUBMITTING", null, now);
        when(store.replay("m", "a", id, key)).thenReturn(Optional.empty()).thenReturn(Optional.of(pending));
        when(store.find("m", "a", id)).thenReturn(Optional.of(pending));
        when(store.finish("m", "a", id, "ACCEPTED", "001", now, null))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("constraint"));
        assertEquals(
                "ORDER_RESULT_UNCONFIRMED",
                assertThrows(BusinessException.class, this::submit).code());
        var restarted = new PaperOrderService(drafts, accounts, Optional.of(auth), Optional.of(store), clock, true);
        assertEquals(pending, restarted.execute(owner, "a", id, key, "challenge", proof));
        verify(store).finish("m", "a", id, "ACCEPTED", "001", now, null);
        verify(accounts).submitPaper("m", "a", "005930", true, "2000", "1", end);
    }
}
