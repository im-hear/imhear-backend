package com.imhear.backend.domain.account.dto;

import java.time.Instant;
import java.util.List;

public record AccountHoldings(AccountSummary account, Instant fetchedAt, List<Holding> holdings) {
    public AccountHoldings {
        holdings = List.copyOf(holdings);
    }
}
