package com.imhear.backend.domain.market.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.service.MarketRankingService;
import java.time.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NaverRankingReaderTests {
    private final NaverMarketClient client = mock(NaverMarketClient.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-21T12:00:00Z"), ZoneOffset.UTC);
    private final NaverRankingReader reader =
            new NaverRankingReader(client, new MarketSettings("live-kiwoom-paper", 30, false));
    private final MarketRankingService service = new MarketRankingService(reader, clock);

    private void respond(String last) {
        respond(last, "2026-12-21T15:30:00+09:00", "70000");
    }

    private void respond(String last, String lastTime, String lastPrice) {
        var root = JsonMapper.builder().build().createObjectNode();
        var rows = root.putArray("datas");
        for (String code : java.util.List.of("005930", "000660", "035420", "005380", "035720", last)) {
            var item = rows.addObject();
            item.put("itemCode", code)
                    .put("localTradedAt", code.equals(last) ? lastTime : "2026-12-21T15:30:00+09:00")
                    .put("closePriceRaw", code.equals(last) ? lastPrice : "70000")
                    .put("fluctuationsRatioRaw", "-0.02")
                    .put("accumulatedTradingValueRaw", "23000000000")
                    .put("accumulatedTradingVolumeRaw", "450000")
                    .put("marketValueFullRaw", "10000000000000001");
            item.putObject("currencyType").put("code", "KRW");
        }
        when(client.get(any())).thenReturn(root);
    }

    @Test
    void keepsPrecisionAndCoalescesRequests() {
        respond("373220");
        var result = service.current();
        assertThat(result.rows()).hasSize(6);
        assertThat(result.rows().getFirst().marketCap()).isEqualTo("10000000000000001");
        assertThat(service.current()).isSameAs(result);
        verify(client).get(any());
    }

    @Test
    void rejectsDuplicateAndDoesNotReturnPartialRanking() {
        respond("005930");
        assertThatThrownBy(service::current).isInstanceOf(MarketFailure.class);
        assertThatThrownBy(service::current).isInstanceOf(MarketFailure.class);
        verify(client).get(any());
    }

    @Test
    void permitsTwelveDigitsAndLabelsStaleRowsWithoutChangingTheirTime() {
        respond("373220", "2026-12-21T06:29:59Z", "999999999999");
        var rows = reader.read(Instant.parse("2026-12-21T06:30:30Z")).rows();
        assertThat(rows.getFirst().status()).isEqualTo("fresh");
        assertThat(rows.getLast().status()).isEqualTo("stale");
        assertThat(rows.getLast().price()).isEqualTo("999999999999");
        assertThat(rows.getLast().asOf()).isEqualTo(Instant.parse("2026-12-21T06:29:59Z"));
    }

    @Test
    void rejectsOversizedPriceAndMixedSeoulDatesEvenOnSameUtcDay() {
        respond("373220", "2026-12-21T06:30:00Z", "1000000000000");
        assertThatThrownBy(service::current).isInstanceOf(MarketFailure.class);
        respond("373220", "2026-12-21T15:00:00Z", "100");
        assertThatThrownBy(() -> reader.read(Instant.parse("2026-12-21T15:01:00Z")))
                .isInstanceOf(MarketFailure.class);
    }

    @Test
    void labelsPreviousSessionAsStaleAndRejectsExpiredAndFutureSnapshots() {
        respond("373220");
        assertThat(reader.read(Instant.parse("2026-12-25T01:00:00Z")).rows())
                .allSatisfy(row -> assertThat(row.status()).isEqualTo("stale"));
        assertThatThrownBy(() -> reader.read(Instant.parse("2026-12-28T06:30:01Z")))
                .isInstanceOf(MarketFailure.class);
        assertThatThrownBy(() -> reader.read(Instant.parse("2026-12-21T06:28:59Z")))
                .isInstanceOf(MarketFailure.class);
    }
}
