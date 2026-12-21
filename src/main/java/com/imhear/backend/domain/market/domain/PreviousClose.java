package com.imhear.backend.domain.market.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/** DATA registers the previous session explicitly for each instrument and trading date. */
public record PreviousClose(
        String dataset, String symbol, LocalDate businessDate, LocalDate referenceDate, BigDecimal price) {
    public enum Direction {
        UP,
        DOWN,
        FLAT
    }

    public boolean validFor(String dataset, String symbol, LocalDate day) {
        return dataset.equals(this.dataset)
                && symbol.equals(this.symbol)
                && day.equals(businessDate)
                && referenceDate != null
                && referenceDate.isBefore(day)
                && price != null
                && price.signum() > 0
                && price.scale() == 0
                && price.precision() <= 12;
    }

    public record Change(BigDecimal amount, BigDecimal rate, Direction direction) {}

    public Change compare(BigDecimal current) {
        BigDecimal amount = current.subtract(price);
        BigDecimal rate = amount.movePointRight(2).divide(price, 2, RoundingMode.HALF_UP);
        Direction direction =
                switch (amount.signum()) {
                    case 1 -> Direction.UP;
                    case -1 -> Direction.DOWN;
                    default -> Direction.FLAT;
                };
        return new Change(amount, rate, direction);
    }
}
