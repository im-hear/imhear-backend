package com.imhear.backend.domain.account.dto;

import java.time.Instant;

public record AccountBalance(AccountSummary account, Instant fetchedAt, Balance balance) {}
