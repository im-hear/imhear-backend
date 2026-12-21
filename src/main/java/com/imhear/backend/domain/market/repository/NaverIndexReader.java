package com.imhear.backend.domain.market.repository;

import com.imhear.backend.domain.market.dto.MarketIndices;
import com.imhear.backend.domain.market.dto.MarketIndices.Index;
import com.imhear.backend.domain.market.exception.MarketFailure;
import java.math.BigDecimal;
import java.net.URI;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

@Component
public class NaverIndexReader {
    private static final URI SOURCE =
            URI.create("https://polling.finance.naver.com/api/realtime/domestic/index/KOSPI,KOSDAQ");
    private final NaverMarketClient client;

    public NaverIndexReader(NaverMarketClient client) {
        this.client = client;
    }

    public MarketIndices read(Instant now) {
        return parse(client.get(SOURCE), now);
    }

    static MarketIndices parse(JsonNode root, Instant now) {
        try {
            var rows = root.path("datas");
            if (!rows.isArray() || rows.size() != 2) throw MarketFailure.unavailable();
            var results = new HashMap<String, Index>();
            for (JsonNode row : rows) {
                String code = field(row, "itemCode");
                String value = field(row, "closePriceRaw");
                String rate = field(row, "fluctuationsRatioRaw");
                Instant time = OffsetDateTime.parse(field(row, "localTradedAt")).toInstant();
                if (!value.matches("[0-9]{1,8}(\\.[0-9]{1,6})?")
                        || new BigDecimal(value).signum() <= 0
                        || !rate.matches("-?[0-9]{1,4}(\\.[0-9]{1,6})?")
                        || time.isAfter(now.plusSeconds(60))
                        || time.isBefore(now.minus(Duration.ofDays(7)))) throw MarketFailure.unavailable();
                results.put(code, new Index(code, value, rate, time));
            }
            var kospi = results.get("KOSPI");
            var kosdaq = results.get("KOSDAQ");
            if (kospi == null
                    || kosdaq == null
                    || Duration.between(kospi.asOf(), kosdaq.asOf()).abs().compareTo(Duration.ofMinutes(5)) > 0)
                throw MarketFailure.unavailable();
            return new MarketIndices(List.of(kospi, kosdaq));
        } catch (DateTimeException e) {
            throw MarketFailure.unavailable(e);
        }
    }

    private static String field(JsonNode row, String name) {
        var value = row.path(name);
        if (!value.isString()) throw MarketFailure.unavailable();
        return value.asString();
    }
}
