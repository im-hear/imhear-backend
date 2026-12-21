package com.imhear.backend.domain.market.repository;

import com.imhear.backend.domain.market.dto.MarketRanking;
import com.imhear.backend.domain.market.exception.MarketFailure;
import java.net.URI;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
public class NaverRankingReader {
    private static final List<String> SYMBOLS = List.of("005930", "000660", "035420", "005380", "035720", "373220");
    private static final URI URL =
            URI.create("https://polling.finance.naver.com/api/realtime/domestic/stock/" + String.join(",", SYMBOLS));
    private final NaverMarketClient client;

    public NaverRankingReader(NaverMarketClient client) {
        this.client = client;
    }

    public MarketRanking read(Instant now) {
        var data = client.get(URL).path("datas");
        if (!data.isArray() || data.size() != SYMBOLS.size()) throw MarketFailure.unavailable();
        var expected = new HashSet<>(SYMBOLS);
        var rows = new ArrayList<MarketRanking.Row>();
        try {
            for (var item : data) {
                var symbol = field(item, "itemCode");
                var time = OffsetDateTime.parse(field(item, "localTradedAt")).toInstant();
                if (!expected.remove(symbol)
                        || time.isAfter(now.plusSeconds(60))
                        || !"KRW".equals(field(item.path("currencyType"), "code"))) throw MarketFailure.unavailable();
                var rate = field(item, "fluctuationsRatioRaw");
                var price = amount(item, "closePriceRaw");
                if ("0".equals(price) || !rate.matches("-?[0-9]{1,3}([.][0-9]{1,4})?"))
                    throw MarketFailure.unavailable();
                rows.add(new MarketRanking.Row(
                        symbol,
                        price,
                        rate,
                        amount(item, "accumulatedTradingValueRaw"),
                        amount(item, "accumulatedTradingVolumeRaw"),
                        amount(item, "marketValueFullRaw"),
                        time));
            }
        } catch (DateTimeException e) {
            throw MarketFailure.unavailable(e);
        }
        return new MarketRanking(List.copyOf(rows));
    }

    private static String field(JsonNode row, String key) {
        var value = row.path(key);
        if (!value.isString()) throw MarketFailure.unavailable();
        return value.asString();
    }

    private static String amount(JsonNode row, String key) {
        var value = field(row, key);
        if (!value.matches("0|[1-9][0-9]{0,19}")) throw MarketFailure.unavailable();
        return value;
    }
}
