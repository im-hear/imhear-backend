package com.imhear.backend.domain.market.events;

import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Locale;
import java.util.TreeMap;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** DATA v1 boundary. No account/order fields or provider HTTP calls belong here. */
public final class QuoteEventDecoder {
    public static final int MAX_BYTES = 1_048_576;
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("uuuuMMddHHmmssSSSSSS", Locale.ROOT).withZone(ZoneOffset.UTC);
    private final String dataset;
    private final JsonMapper json = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    public QuoteEventDecoder(String dataset) {
        this.dataset = dataset;
    }

    public DecodedEvent decode(EventRecord record) {
        try {
            require(record.value() != null && record.value().length <= MAX_BYTES, "INVALID_SIZE");
            require(record.key() != null && record.key().length == 6, "INVALID_KEY");
            require(record.topic().equals("imhear." + dataset + ".derived.v1"), "WRONG_TOPIC");
            String key = utf8(record.key());
            JsonNode root = json.readTree(utf8(record.value()));
            require(root != null && root.isObject(), "INVALID_JSON");
            require(
                    root.path("schemaVersion").isIntegralNumber()
                            && root.path("schemaVersion").asInt() == 1,
                    "UNSUPPORTED_VERSION");
            require(text(root, "dataset").equals(dataset), "WRONG_DATASET");
            String symbol = text(root, "symbol");
            require(symbol.matches("[0-9]{6}") && key.equals(symbol), "INVALID_KEY");
            String eventId = hex(root, "eventId");
            String type = text(root, "type");
            JsonNode data = root.path("data");
            require(data.isObject(), "INVALID_DATA");
            String canonical = json.writeValueAsString(sorted(root, 0));
            String fingerprint = sha256(canonical.getBytes(StandardCharsets.UTF_8));
            if (type.equals("bar.updated")) {
                return new DecodedEvent(DecodedEvent.Kind.BAR, null, canonical, fingerprint);
            }
            if (type.equals("price.alert")) {
                return new DecodedEvent(DecodedEvent.Kind.ALERT, null, canonical, fingerprint);
            }
            require(type.equals("quote.updated"), "UNSUPPORTED_TYPE");
            require(text(data, "market").equals("KRX") && text(data, "currency").equals("KRW"), "INVALID_MARKET");
            require(
                    text(data, "source").equals("kiwoom-ticks")
                            && text(data, "coverage").equals("unknown"),
                    "INVALID_SOURCE");
            String sourceId = hex(data, "sourceEventId");
            require(
                    eventId.equals(sha256(
                            (dataset + ":" + symbol + ":quote.updated:" + sourceId).getBytes(StandardCharsets.UTF_8))),
                    "INVALID_EVENT_ID");
            String price = text(data, "price");
            require(price.matches("[1-9][0-9]{0,11}"), "INVALID_PRICE");
            Instant asOf = Instant.parse(text(data, "asOf"));
            Instant receivedAt = Instant.parse(text(data, "receivedAt"));
            require(asOf.getNano() % 1000 == 0 && receivedAt.getNano() % 1000 == 0, "INVALID_TIME_PRECISION");
            String order = text(data, "orderKey");
            require(order.matches("[0-9]{36}") && order.startsWith(TIME.format(asOf)), "INVALID_ORDER_KEY");
            long cumulative = Long.parseLong(order.substring(20));
            require(cumulative > 0 && cumulative <= 1_000_000_000_000_000L, "INVALID_ORDER_KEY");
            require(
                    data.path("sample").isBoolean() && data.path("sample").asBoolean() == dataset.startsWith("replay-"),
                    "INVALID_SAMPLE");
            return new DecodedEvent(
                    DecodedEvent.Kind.QUOTE,
                    new QuoteEvent(
                            eventId,
                            dataset,
                            symbol,
                            sourceId,
                            price,
                            asOf,
                            receivedAt,
                            order,
                            data.path("sample").asBoolean()),
                    canonical,
                    fingerprint);
        } catch (InvalidQuoteEvent error) {
            throw error;
        } catch (RuntimeException error) {
            throw new InvalidQuoteEvent("MALFORMED_EVENT");
        }
    }

    private static Object sorted(JsonNode node, int depth) {
        require(depth <= 32, "EXCESSIVE_DEPTH");
        if (node.isObject()) {
            var result = new TreeMap<String, Object>();
            for (var field : node.properties()) {
                result.put(field.getKey(), sorted(field.getValue(), depth + 1));
            }
            return result;
        }
        if (node.isArray()) {
            var result = new ArrayList<Object>();
            for (var value : node) {
                result.add(sorted(value, depth + 1));
            }
            return result;
        }
        return node;
    }

    private static String utf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (java.nio.charset.CharacterCodingException error) {
            throw new InvalidQuoteEvent("INVALID_UTF8");
        }
    }

    private static String text(JsonNode node, String name) {
        require(node.path(name).isString(), "MISSING_OR_INVALID_FIELD");
        return node.path(name).asString();
    }

    private static String hex(JsonNode node, String name) {
        String value = text(node, name);
        require(value.matches("[a-f0-9]{64}"), "INVALID_ID");
        return value;
    }

    private static void require(boolean value, String reason) {
        if (!value) {
            throw new InvalidQuoteEvent(reason);
        }
    }

    public static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
