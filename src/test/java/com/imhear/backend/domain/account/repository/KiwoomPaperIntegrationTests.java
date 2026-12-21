package com.imhear.backend.domain.account.repository;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.imhear.backend.domain.account.service.AccountService;
import java.math.BigInteger;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "IMHEAR_PAPER_READ_TEST", matches = "true")
class KiwoomPaperIntegrationTests {
    @Test
    void readsPaperAccountWithoutLoggingFinancialData() {
        var client = new KiwoomAccountClient(
                System.getenv("KIWOOM_APP_KEY"),
                System.getenv("KIWOOM_APP_SECRET"),
                System.getenv("KIWOOM_ACCOUNT_NUMBER"));
        var service = new AccountService(
                List.of(new AccountService.Connection("test-member", "test-account", client)), Clock.systemUTC());
        var history = service.orders("test-member", "test-account");
        assertTrue(history.orders().stream().allMatch(row -> row.quantity() > 0));
        var buy = service.tradingLimits("test-member", "test-account", "005930", true, null);
        var limit = service.tradingLimits("test-member", "test-account", "005930", true, buy.referencePrice());
        var sell = service.tradingLimits("test-member", "test-account", "005930", false, null);
        for (var result : List.of(buy, limit, sell)) {
            assertTrue(new BigInteger(result.referencePrice()).signum() > 0);
            assertTrue(new BigInteger(result.availableQuantity()).signum() >= 0);
            assertTrue(new BigInteger(result.availableAmount()).signum() >= 0);
        }
        var balance = service.balance("test-member", "test-account").balance();
        assertTrue(balance.cashBalance() != null && balance.totalEvaluation() != null);
        var holdings = service.holdings("test-member", "test-account").holdings();
        assertTrue(holdings.stream().allMatch(row -> row.quantity() != null && row.symbol() != null));
    }
}
