package com.imhear.backend.domain.notification.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public record Inbox(
        long unreadCount,
        List<Item> items,
        List<Rule> rules,
        boolean tradeAlerts,
        boolean newsAlerts,
        boolean disclosureAlerts,
        List<String> watched) {
    public record Item(
            String id,
            String kind,
            String symbol,
            String message,
            Instant createdAt,
            boolean read,
            String originalUrl) {}

    public record Rule(String id, String symbol, String direction, long target) {}

    public record NewRule(
            @NotNull String symbol,
            @NotNull @Pattern(regexp = "ABOVE|BELOW") String direction,
            @NotNull @Min(1) @Max(999999999999L) Long target) {}

    public record Settings(
            @NotNull Boolean tradeAlerts,
            @NotNull Boolean newsAlerts,
            @NotNull Boolean disclosureAlerts,
            @NotNull @Size(max = 6) List<@NotNull String> watched) {}
}
