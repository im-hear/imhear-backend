package com.imhear.backend.domain.market.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class PreviousCloseTests {
    private static final LocalDate DAY = LocalDate.parse("2026-12-21");

    private PreviousClose close(String price) {
        return new PreviousClose("live-paper", "005930", DAY, DAY.minusDays(3), new BigDecimal(price));
    }

    @ParameterizedTest
    @CsvSource({
        "75000,73000,2000,2.74,UP",
        "73000,75000,-2000,-2.67,DOWN",
        "73000,73000,0,0.00,FLAT",
        "20001,20000,1,0.01,UP",
        "19999,20000,-1,-0.01,DOWN",
        "99999,100000,-1,0.00,DOWN",
        "999999999999,1,999999999998,99999999999800.00,UP"
    })
    void roundsOnlyTheFinalPercentage(String price, String base, String amount, String rate, String direction) {
        var result = close(base).compare(new BigDecimal(price));
        assertEquals(amount, result.amount().toPlainString());
        assertEquals(rate, result.rate().toPlainString());
        assertEquals(direction, result.direction().name());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "1000000000000"})
    void rejectsInvalidWon(String amount) {
        assertFalse(close(amount).validFor("live-paper", "005930", DAY));
    }
}
