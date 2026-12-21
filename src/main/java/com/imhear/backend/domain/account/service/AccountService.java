package com.imhear.backend.domain.account.service;

import com.imhear.backend.domain.account.dto.*;
import com.imhear.backend.domain.account.exception.AccountError;
import com.imhear.backend.domain.account.repository.AccountReader;
import com.imhear.backend.global.error.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

public class AccountService {
    public record Connection(String memberId, String accountId, AccountReader reader) {
        AccountSummary summary() {
            return new AccountSummary(accountId, "paper", "kiwoom-rest", "KRW");
        }
    }

    private final Map<String, Connection> byMember;
    private final Clock clock;

    public AccountService(List<Connection> connections, Clock clock) {
        var index = new HashMap<String, Connection>();
        var ids = new HashSet<String>();
        for (var connection : connections) {
            if (index.putIfAbsent(connection.memberId(), connection) != null || !ids.add(connection.accountId())) {
                throw new IllegalArgumentException("Duplicate account binding");
            }
        }
        this.byMember = Map.copyOf(index);
        this.clock = clock;
    }

    public List<AccountSummary> accounts(String memberId) {
        return connection(memberId).map(c -> List.of(c.summary())).orElse(List.of());
    }

    public AccountBalance balance(String memberId, String accountId) {
        var account = authorized(memberId, accountId);
        var balance = account.reader().balance();
        return new AccountBalance(account.summary(), clock.instant(), balance);
    }

    public AccountHoldings holdings(String memberId, String accountId) {
        var account = authorized(memberId, accountId);
        var holdings = account.reader().holdings();
        return new AccountHoldings(account.summary(), clock.instant(), holdings);
    }

    public void requireOwner(String memberId, String accountId) {
        authorized(memberId, accountId);
    }

    public TradingLimits tradingLimits(
            String memberId, String accountId, String symbol, boolean buy, String limitPrice) {
        return authorized(memberId, accountId).reader().limits(symbol, buy, limitPrice);
    }

    public PaperReceipt submitPaper(
            String memberId,
            String accountId,
            String symbol,
            boolean buy,
            String limitPrice,
            String quantity,
            Instant expiresAt) {
        return authorized(memberId, accountId).reader().submitPaper(symbol, buy, limitPrice, quantity, expiresAt);
    }

    private Optional<Connection> connection(String memberId) {
        if (byMember.isEmpty()) throw new BusinessException(AccountError.DISABLED);
        return Optional.ofNullable(byMember.get(memberId));
    }

    private Connection authorized(String memberId, String accountId) {
        return connection(memberId)
                .filter(c -> c.accountId().equals(accountId))
                .orElseThrow(() -> new BusinessException(AccountError.NOT_FOUND));
    }
}
