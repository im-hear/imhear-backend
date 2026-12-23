package com.imhear.backend.domain.market.service;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.dto.MarketData;
import com.imhear.backend.domain.market.dto.PreviousCloseStatus;
import com.imhear.backend.domain.market.dto.QuoteChange;
import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.repository.PipelineStore;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class MarketService {
    private static final ZoneId KRX_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter ORDER_TIME =
            DateTimeFormatter.ofPattern("uuuuMMddHHmmssSSSSSS", Locale.ROOT).withZone(ZoneOffset.UTC);
    private final PipelineStore store;
    private final MarketSettings settings;
    private final Clock clock;
    private final JsonMapper json;
    private final Counter previousCloseFailures;

    public MarketService(
            PipelineStore store, MarketSettings settings, Clock clock, JsonMapper json, MeterRegistry metrics) {
        this.store = store;
        this.settings = settings;
        this.clock = clock;
        this.json = json;
        this.previousCloseFailures = metrics.counter("market.previous.close.failures");
    }

    public MarketData.Quote quote(String symbol) {
        return withPreviousClose(latestQuote(symbol));
    }

    // SSE recovery consumes only the original tick through snapshot().
    public MarketData.Quote snapshotWithChange(String symbol) {
        return withPreviousClose(snapshot(symbol));
    }

    private MarketData.Quote withPreviousClose(MarketData.Quote quote) {
        if (quote.asOf() == null || quote.sample() || quote.status().equals("future")) {
            return quote.withChange(QuoteChange.absent(PreviousCloseStatus.NOT_APPLICABLE), quote.status());
        }
        var change = lookupChange(quote);
        return quote.withChange(change, quoteStatus(quote.asOf(), quote.sample()));
    }

    private QuoteChange lookupChange(MarketData.Quote quote) {
        var day = quote.asOf().atZone(KRX_ZONE).toLocalDate();
        // Resolve only the selected tick, never both stale cache and DB candidates.
        try {
            var reference = store.previousClose(quote.dataset(), quote.symbol(), day);
            if (reference.isEmpty()) {
                return QuoteChange.absent(PreviousCloseStatus.MISSING);
            }
            var close = reference.get();
            if (!close.validFor(quote.dataset(), quote.symbol(), day)) {
                return QuoteChange.absent(PreviousCloseStatus.INVALID);
            }
            var change = close.compare(new BigDecimal(quote.price()));
            return new QuoteChange(
                    close.price().toPlainString(),
                    close.referenceDate(),
                    change.amount().toPlainString(),
                    change.rate().toPlainString(),
                    change.direction(),
                    PreviousCloseStatus.AVAILABLE);
        } catch (DataAccessException failure) {
            previousCloseFailures.increment();
            return QuoteChange.absent(PreviousCloseStatus.UNAVAILABLE);
        }
    }

    private MarketData.Quote latestQuote(String symbol) {
        validateSymbol(symbol);
        MarketData.Quote cached = null;
        try {
            var raw = store.cachedQuote(settings.dataset(), symbol);
            if (raw.isPresent()) {
                cached = decodeQuote(raw.get(), symbol);
                if (!cached.status().equals("stale")) {
                    return cached;
                }
            }
        } catch (RuntimeException ignored) {
            // 캐시 장애나 손상은 원천 DB 조회로 복구한다.
        }
        try {
            var raw = store.persistedQuote(settings.dataset(), symbol);
            if (raw.isPresent()) {
                return decodeQuote(raw.get(), symbol);
            }
        } catch (RuntimeException error) {
            if (cached != null) {
                return cached;
            }
            throw MarketFailure.unavailable(error);
        }
        if (cached != null) {
            return cached;
        }
        throw MarketFailure.quoteNotFound();
    }

    /** Reconnection snapshots must not fall back to a potentially lagging Redis value. */
    public MarketData.Quote snapshot(String symbol) {
        validateSymbol(symbol);
        Optional<String> raw;
        try {
            raw = store.persistedQuote(settings.dataset(), symbol);
            if (raw.isPresent()) {
                return decodeQuote(raw.get(), symbol);
            }
        } catch (RuntimeException error) {
            throw MarketFailure.unavailable(error);
        }
        throw MarketFailure.quoteNotFound();
    }

    MarketData.Quote decodeQuote(String raw, String symbol) {
        JsonNode n = document(raw);
        if (n.path("schemaVersion").asInt() != 1
                || !text(n, "dataset").equals(settings.dataset())
                || !text(n, "symbol").equals(symbol)
                || !text(n, "market").equals("KRX")) {
            throw MarketFailure.unavailable();
        }
        String price = price(n, "price");
        String eventId = text(n, "eventId");
        if (!eventId.matches("[a-f0-9]{64}")) {
            throw MarketFailure.unavailable();
        }
        String ticksSource = settings.provider() + "-ticks";
        String restSource = settings.provider() + "-rest-price";
        String source = n.has("source") ? text(n, "source") : ticksSource;
        if (!source.equals(ticksSource) && !source.equals(restSource)) {
            throw MarketFailure.unavailable();
        }
        boolean rest = source.equals(restSource);
        if (rest && (!n.path("eventTime").isNull() || settings.dataset().startsWith("replay-"))) {
            throw MarketFailure.unavailable();
        }
        Instant asOf = rest ? null : instant(n, "eventTime");
        Instant chartAsOf = rest ? (n.path("chartAsOf").isNull() ? null : instant(n, "chartAsOf")) : asOf;
        Instant received = instant(n, "receivedAt");
        boolean sample = settings.dataset().startsWith("replay-");
        String status = rest ? "unverified" : quoteStatus(asOf, sample);
        return new MarketData.Quote(
                1,
                settings.dataset(),
                symbol,
                price,
                "KRW",
                asOf,
                received,
                eventId,
                source,
                status,
                "unknown",
                sample,
                settings.maxAgeSeconds(),
                "provisional-v1",
                null,
                chartAsOf,
                rest ? null : eventId,
                rest ? null : orderKey(n, asOf));
    }

    public MarketData.Bars bars(String symbol, Instant start, Instant end, int interval) {
        validateSymbol(symbol);
        if (!Set.of(1, 5, 15, 30, 60).contains(interval)
                || !start.isBefore(end)
                || Duration.between(start, end).compareTo(Duration.ofDays(7)) > 0
                || !aligned(start, interval)
                || !aligned(end, interval)) {
            throw MarketFailure.invalid();
        }
        try {
            List<String> raw = store.minuteBars(settings.dataset(), symbol, start, end);
            if (raw.size() > 10080) {
                throw MarketFailure.unavailable();
            }
            // 수집된 분만 집계하고 미수집 구간은 가상의 봉으로 채우지 않는다.
            var groups = new TreeMap<Instant, List<JsonNode>>();
            var seen = new HashSet<Instant>();
            var sources = Set.of(settings.provider() + "-ticks", settings.provider() + "-rest-minute");
            String source = raw.isEmpty() ? settings.provider() + "-ticks" : text(document(raw.getFirst()), "source");
            Instant previous = null;
            for (String item : raw) {
                JsonNode n = document(item);
                Instant time = instant(n, "start");
                if (!aligned(time, 1)
                        || time.isBefore(start)
                        || !time.isBefore(end)
                        || !seen.add(time)
                        || (previous != null && time.isBefore(previous))
                        || n.path("intervalSeconds").asInt() != 60
                        || !sources.contains(text(n, "source"))
                        || (!settings.provider().equals("kiwoom") && !source.equals(text(n, "source")))
                        || !text(n, "status").equals("provisional")
                        || !text(n, "coverage").equals("unknown")) {
                    throw MarketFailure.unavailable();
                }
                for (String field : List.of("open", "high", "low", "close")) {
                    price(n, field);
                }
                var low = new BigDecimal(price(n, "low"));
                var high = new BigDecimal(price(n, "high"));
                for (String field : List.of("open", "close")) {
                    var value = new BigDecimal(price(n, field));
                    if (value.compareTo(low) < 0 || value.compareTo(high) > 0) {
                        throw MarketFailure.unavailable();
                    }
                }
                if (!source.equals(text(n, "source"))) source = "kiwoom-mixed";
                volume(n);
                positiveLong(n, "version");
                Instant bucket =
                        Instant.ofEpochSecond(Math.floorDiv(time.getEpochSecond(), interval * 60L) * interval * 60L);
                groups.computeIfAbsent(bucket, key -> new ArrayList<>()).add(n);
                previous = time;
            }
            var result = new ArrayList<MarketData.Bar>();
            Instant priorMinute = null;
            for (var entry : groups.entrySet()) {
                var members = entry.getValue();
                result.add(aggregate(entry.getKey(), members, interval, gapBefore(priorMinute, members.getFirst())));
                priorMinute = instant(members.getLast(), "start");
            }
            return new MarketData.Bars(
                    1,
                    settings.dataset(),
                    symbol,
                    start,
                    end,
                    interval,
                    source,
                    "unknown",
                    settings.dataset().startsWith("replay-"),
                    List.copyOf(result));
        } catch (RuntimeException error) {
            throw MarketFailure.unavailable(error);
        }
    }

    private String gapBefore(Instant previous, JsonNode first) {
        if (previous == null) return "none";
        var current = instant(first, "start");
        if (current.equals(previous.plusSeconds(60))) return "none";
        var prior = previous.atZone(KRX_ZONE);
        var next = current.atZone(KRX_ZONE);
        // A day change alone cannot prove that no session was missed.
        if (next.toLocalTime().equals(java.time.LocalTime.of(9, 0))
                && prior.toLocalTime().equals(java.time.LocalTime.of(19, 59))
                && prior.toLocalDate()
                        .toString()
                        .equals(first.path("previousTradingDay").asString(""))) return "closed";
        return "unknown";
    }

    private MarketData.Bar aggregate(Instant start, List<JsonNode> members, int interval, String gap) {
        String source = text(members.getFirst(), "source");
        BigDecimal high = BigDecimal.ZERO;
        BigDecimal low = new BigDecimal("999999999999");
        long volume = 0;
        StringBuilder revisions = new StringBuilder();
        for (var n : members) {
            if (!source.equals(text(n, "source"))) source = "kiwoom-mixed";
            high = high.max(new BigDecimal(price(n, "high")));
            low = low.min(new BigDecimal(price(n, "low")));
            volume = Math.addExact(volume, volume(n));
            revisions
                    .append(instant(n, "start"))
                    .append(':')
                    .append(text(n, "source"))
                    .append(':')
                    .append(positiveLong(n, "version"))
                    .append(';');
        }
        String revision;
        try {
            revision = HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(revisions.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
        return new MarketData.Bar(
                start,
                interval * 60,
                price(members.getFirst(), "open"),
                high.toPlainString(),
                low.toPlainString(),
                price(members.getLast(), "close"),
                volume,
                revision,
                members.size(),
                gap,
                source,
                "provisional",
                "unknown");
    }

    private JsonNode document(String raw) {
        if (raw == null || raw.length() > 1024 * 1024) {
            throw MarketFailure.unavailable();
        }
        return json.readTree(raw);
    }

    private static String text(JsonNode n, String field) {
        if (!n.path(field).isString()) {
            throw MarketFailure.unavailable();
        }
        return n.path(field).asString();
    }

    private static String price(JsonNode n, String field) {
        String value = text(n, field);
        if (!value.matches("[1-9][0-9]{0,11}")) {
            throw MarketFailure.unavailable();
        }
        return value;
    }

    private static long positiveLong(JsonNode n, String field) {
        if (!n.path(field).isIntegralNumber()
                || !n.path(field).canConvertToLong()
                || n.path(field).asLong() <= 0) {
            throw MarketFailure.unavailable();
        }
        return n.path(field).asLong();
    }

    private static long volume(JsonNode n) {
        // 제공자가 반환한 무거래 분봉의 0 거래량은 체결 기반 봉과 구분한다.
        if (Set.of("kis-rest-minute", "kiwoom-rest-minute").contains(text(n, "source"))
                && n.path("volume").isIntegralNumber()
                && n.path("volume").canConvertToLong()
                && n.path("volume").asLong() == 0) {
            return 0;
        }
        return positiveLong(n, "volume");
    }

    private String orderKey(JsonNode n, Instant eventTime) {
        // Historical KIS snapshots may lack the cumulative volume. Never invent an ordering key.
        if (!n.has("cumulativeVolume") && settings.provider().equals("kis")) {
            return null;
        }
        long cumulative = positiveLong(n, "cumulativeVolume");
        int year = eventTime.atOffset(ZoneOffset.UTC).getYear();
        if (cumulative > 1_000_000_000_000_000L || eventTime.getNano() % 1000 != 0 || year < 1 || year > 9999) {
            throw MarketFailure.unavailable();
        }
        return ORDER_TIME.format(eventTime) + String.format(Locale.ROOT, "%016d", cumulative);
    }

    private static Instant instant(JsonNode n, String field) {
        return Instant.parse(text(n, field));
    }

    private static boolean aligned(Instant time, int interval) {
        return time.getNano() == 0 && time.getEpochSecond() % (interval * 60L) == 0;
    }

    private static void validateSymbol(String symbol) {
        if (!symbol.matches("[0-9]{6}")) {
            throw MarketFailure.invalid();
        }
    }

    private String quoteStatus(Instant asOf, boolean sample) {
        if (sample) {
            return "sample";
        }
        // 수신 시각이 아닌 원천 체결 시각으로 표시 신선도를 판단한다.
        Instant now = clock.instant();
        if (asOf.isAfter(now)) {
            return "future";
        }
        Duration age = Duration.between(asOf, now);
        if (age.compareTo(Duration.ofSeconds(settings.maxAgeSeconds())) > 0) {
            return "stale";
        }
        return "fresh";
    }
}
