package com.imhear.backend.domain.account.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.account.dto.*;
import com.imhear.backend.domain.account.repository.AccountReader;
import com.imhear.backend.domain.account.service.AccountService.Connection;
import com.imhear.backend.global.error.BusinessException;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;

class AccountServiceTests {
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC);
    private final AccountReader one = mock(AccountReader.class), two = mock(AccountReader.class);
    private final AccountService service =
            new AccountService(List.of(new Connection("a", "first", one), new Connection("b", "second", two)), clock);

    @Test
    void listIsLocalAndMemberScoped() {
        assertThat(service.accounts("a")).containsExactly(new AccountSummary("first", "paper", "kiwoom-rest", "KRW"));
        assertThat(service.accounts("unknown")).isEmpty();
        verifyNoInteractions(one, two);
    }

    @Test
    void missingAndForeignAccountAreIndistinguishableBeforeAnyRequest() {
        for (var id : List.of("first", "missing")) {
            assertThatThrownBy(() -> service.submitPaper("b", id, "005930", true, null, "1", Instant.MAX))
                    .isInstanceOfSatisfying(
                            BusinessException.class, e -> assertThat(e.code()).isEqualTo("PAPER_ACCOUNT_NOT_FOUND"));
            assertThatThrownBy(() -> service.balance("b", id))
                    .isInstanceOfSatisfying(
                            BusinessException.class, e -> assertThat(e.code()).isEqualTo("PAPER_ACCOUNT_NOT_FOUND"));
            assertThatThrownBy(() -> service.holdings("b", id))
                    .isInstanceOfSatisfying(
                            BusinessException.class, e -> assertThat(e.code()).isEqualTo("PAPER_ACCOUNT_NOT_FOUND"));
            assertThatThrownBy(() -> service.orders("b", id))
                    .isInstanceOfSatisfying(
                            BusinessException.class, e -> assertThat(e.code()).isEqualTo("PAPER_ACCOUNT_NOT_FOUND"));
        }
        verifyNoInteractions(one, two);
    }

    @Test
    void refusesAResponseSpanningTwoSeoulDates() {
        var crossing = mock(Clock.class);
        var boundary = Instant.parse("2026-12-01T15:00:00Z");
        when(crossing.instant()).thenReturn(boundary.minusMillis(1), boundary);
        var scoped = new AccountService(List.of(new Connection("a", "first", one)), crossing);
        assertThatThrownBy(() -> scoped.orders("a", "first"))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code())
                        .isEqualTo("PAPER_ACCOUNT_PROVIDER_UNAVAILABLE"));
        verify(one).orders(LocalDate.of(2026, 12, 1));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "0,5,OPEN",
        "2,3,PARTIAL",
        "5,0,FILLED",
        "0,0,UNCONFIRMED",
        "2,0,UNCONFIRMED",
        "2,1,UNCONFIRMED"
    })
    void distinguishesExecutionFromDisappearingQuantity(long filled, long remaining, PaperOrderRow.Status status) {
        var row = new PaperOrderRow("0000123", "005930", "BUY", 5, 0, filled, remaining);
        assertThat(row.getStatus()).isEqualTo(status);
    }

    @Test
    void ordersUseOnlyTheOwnersReaderAndSwitchDatesAtSeoulMidnight() {
        var before = LocalDate.of(2026, 12, 1);
        var after = before.plusDays(1);
        var midnight = Instant.parse("2026-12-01T15:00:00Z");
        var bindings = List.of(new Connection("a", "first", one), new Connection("b", "second", two));
        var row = new PaperOrderRow("0000123", "005930", "BUY", 5, 70000, 2, 3);
        when(two.orders(before)).thenReturn(List.of(row));
        when(two.orders(after)).thenReturn(List.of());
        var yesterday = new AccountService(bindings, Clock.fixed(midnight.minusNanos(1), ZoneOffset.UTC));
        var today = new AccountService(bindings, Clock.fixed(midnight, ZoneOffset.UTC));
        assertThat(yesterday.orders("b", "second")).isEqualTo(new PaperOrderHistory("second", before, List.of(row)));
        assertThat(today.orders("b", "second")).isEqualTo(new PaperOrderHistory("second", after, List.of()));
        verify(two).orders(before);
        verify(two).orders(after);
        verifyNoMoreInteractions(one, two);
    }

    @Test
    void balanceAndHoldingsAreReadFromDifferentBindings() {
        when(one.balance()).thenReturn(new Balance("13", "40"));
        when(two.holdings()).thenReturn(List.of());
        var balance = service.balance("a", "first");
        assertThat(balance.balance().cashBalance()).isEqualTo("13");
        assertThat(balance.fetchedAt()).isEqualTo(clock.instant());
        assertThat(service.holdings("b", "second").holdings()).isEmpty();
        verify(one).balance();
        verify(two).holdings();
        verifyNoMoreInteractions(one, two);
    }
}
