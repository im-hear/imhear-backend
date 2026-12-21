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
        }
        verifyNoInteractions(one, two);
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
