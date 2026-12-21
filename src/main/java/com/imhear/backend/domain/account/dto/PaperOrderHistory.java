package com.imhear.backend.domain.account.dto;

import java.time.LocalDate;
import java.util.List;

public record PaperOrderHistory(String accountId, LocalDate date, List<PaperOrderRow> orders) {
    public PaperOrderHistory {
        orders = List.copyOf(orders);
    }
}
