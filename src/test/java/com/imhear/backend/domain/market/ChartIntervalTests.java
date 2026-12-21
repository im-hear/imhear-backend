package com.imhear.backend.domain.market;

import static com.imhear.backend.domain.market.domain.ChartInterval.*;
import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.market.domain.ChartRange;
import com.imhear.backend.domain.market.domain.DailyBar;
import com.imhear.backend.global.error.BusinessException;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ChartIntervalTests {
    private static final LocalDate TODAY = LocalDate.parse("2025-01-06");
    private static final Instant UPDATED = Instant.parse("2025-01-06T00:00:00Z");
    private static final DailyBar MON = new DailyBar(LocalDate.parse("2024-12-30"), 100, 130, 95, 120, 25, UPDATED);
    private static final DailyBar THU =
            new DailyBar(LocalDate.parse("2025-01-02"), 115, 124, 80, 85, 75, UPDATED.minusSeconds(86400));
    private static final List<DailyBar> ROWS = List.of(MON, THU);
    private static final ChartRange WEEK_RANGE = ChartRange.parse("2024-12-30", "2025-01-05");

    @Test
    void crossesYearAndSkipsMissingDaysKeepingLatestCorrection() {
        assertEquals(
                List.of(new Candle(
                        WEEK_RANGE.start(), WEEK_RANGE.end(), 100, 130, 80, 85, 100, 2, false, false, UPDATED)),
                WEEK.aggregate(ROWS, WEEK_RANGE, TODAY));
        assertEquals(2, DAY.aggregate(ROWS, WEEK_RANGE, TODAY).size());
        assertTrue(WEEK.aggregate(List.of(), WEEK_RANGE, TODAY).isEmpty());
    }

    @Test
    void clipsBothMonthsAndDistinguishesOngoingFromClipped() {
        var bars = MONTH.aggregate(ROWS, WEEK_RANGE, TODAY);
        assertEquals(
                List.of(
                        new Candle(
                                MON.date(),
                                LocalDate.parse("2024-12-31"),
                                100,
                                130,
                                95,
                                120,
                                25,
                                1,
                                true,
                                false,
                                UPDATED),
                        new Candle(
                                LocalDate.parse("2025-01-01"),
                                WEEK_RANGE.end(),
                                115,
                                124,
                                80,
                                85,
                                75,
                                1,
                                true,
                                true,
                                THU.fetchedAt())),
                bars);
        var whole = MONTH.aggregate(List.of(THU), ChartRange.parse("2025-01-01", "2025-01-31"), TODAY)
                .getFirst();
        assertFalse(whole.partial());
        assertTrue(whole.inProgress());
    }

    @Test
    void handlesLeapDayAndSkipsEmptyMonth() {
        var leap = new DailyBar(LocalDate.parse("2024-02-29"), 1, 1, 1, 1, 0, UPDATED);
        var bars = MONTH.aggregate(List.of(leap, MON), ChartRange.parse("2024-02-01", "2024-12-31"), TODAY);
        assertEquals(2, bars.size());
        assertEquals(leap.date(), bars.getFirst().endDate());
        assertFalse(bars.getFirst().partial());
        assertEquals(0, bars.getFirst().volume());
    }

    @Test
    void weekBoundariesUseMondayAndSunday() {
        var next = new DailyBar(TODAY, 1, 1, 1, 1, 0, UPDATED);
        var bars = WEEK.aggregate(List.of(THU, next), new ChartRange(THU.date(), TODAY), TODAY);
        assertEquals(2, bars.size());
        assertEquals(THU.date(), bars.getFirst().startDate());
        assertEquals(TODAY.minusDays(1), bars.getFirst().endDate());
        assertEquals(TODAY, bars.getLast().startDate());
        assertTrue(bars.getLast().partial());
    }

    @Test
    void rejectsBadSequenceOutOfRangeAndOverflow() {
        var huge = new DailyBar(MON.date(), 1, 1, 1, 1, Long.MAX_VALUE, UPDATED);
        for (var rows : List.of(List.of(MON, MON), List.of(THU, MON), List.of(huge, THU))) {
            assertThrows(BusinessException.class, () -> WEEK.aggregate(rows, WEEK_RANGE, TODAY));
        }
        assertThrows(BusinessException.class, () -> DAY.aggregate(ROWS, new ChartRange(MON.date(), MON.date()), TODAY));
        assertThrows(BusinessException.class, () -> DAY.aggregate(ROWS, WEEK_RANGE, MON.date()));
    }

    @ParameterizedTest
    @CsvSource({"0,2,0,1,2", "3,2,1,1,1", "1,3,2,2,0", "2,3,1,4,0", "1,1,1,1,-1"})
    void rejectsCorruptValues(long open, long high, long low, long close, long volume) {
        assertThrows(BusinessException.class, () -> new DailyBar(TODAY, open, high, low, close, volume, UPDATED));
    }

    @Test
    void inclusiveLimitAndSingleDay() {
        assertDoesNotThrow(() -> new ChartRange(TODAY, TODAY.plusDays(3659)));
        assertThrows(BusinessException.class, () -> new ChartRange(TODAY, TODAY.plusDays(3660)));
        assertEquals(
                MON.date(),
                DAY.aggregate(List.of(MON), new ChartRange(MON.date(), MON.date()), TODAY)
                        .getFirst()
                        .endDate());
    }
}
