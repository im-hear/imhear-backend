package com.imhear.backend.domain.market.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.service.MarketRankingService;
import java.time.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class NaverRankingReaderTests {
    private final NaverMarketClient client = mock(NaverMarketClient.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-21T12:00:00Z"), ZoneOffset.UTC);
    private final MarketRankingService service = new MarketRankingService(new NaverRankingReader(client), clock);

    private void respond(String last) {
        var root = JsonMapper.builder().build().createObjectNode();
        var rows = root.putArray("datas");
        for (String code : java.util.List.of("005930", "000660", "035420", "005380", "035720", last)) {
            var item = rows.addObject();
            item.put("itemCode", code)
                    .put("localTradedAt", "2026-12-21T15:30:00+09:00")
                    .put("closePriceRaw", "70000")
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
}
