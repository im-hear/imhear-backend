package com.imhear.backend.domain.market.events;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class QuoteEventDecoderTests {
    static final String DATASET = "replay-kiwoom-quote-example";

    static String example() throws Exception {
        try (var in = QuoteEventDecoderTests.class.getResourceAsStream("/market/quote-updated.json")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static EventRecord record(String payload) {
        return new EventRecord(
                "imhear." + DATASET + ".derived.v1",
                0,
                0,
                "005930".getBytes(StandardCharsets.UTF_8),
                payload.getBytes(StandardCharsets.UTF_8));
    }

    final QuoteEventDecoder decoder = new QuoteEventDecoder(DATASET);

    @Test
    void acceptsDataExampleAndPreservesIdentity() throws Exception {
        var event = decoder.decode(record(example()));
        assertEquals("70000", event.quote().price());
        assertEquals("202612070000010000000000000000000103", event.quote().orderKey());
        assertEquals(
                "50e4da37ca6a9869ebe60365abcb67c0d13a2500aa1b25cd62c0322c204976a6",
                event.quote().eventId());
    }

    @Test
    void fingerprintIgnoresObjectOrderAndWhitespace() throws Exception {
        var a = decoder.decode(record(example()));
        var b = decoder.decode(record(example().replace("\n", "").replace("  ", "")));
        assertEquals(a.fingerprint(), b.fingerprint());
    }

    @Test
    void rejectsWrongKeyAndTopic() throws Exception {
        var value = example().getBytes(StandardCharsets.UTF_8);
        assertThrows(
                InvalidQuoteEvent.class,
                () -> decoder.decode(
                        new EventRecord("imhear." + DATASET + ".derived.v1", 0, 0, "000660".getBytes(), value)));
        assertThrows(
                InvalidQuoteEvent.class,
                () -> decoder.decode(new EventRecord("wrong", 0, 0, "005930".getBytes(), value)));
    }

    @Test
    void rejectsMalformedContracts() throws Exception {
        String raw = example();
        for (String invalid : new String[] {
            raw.replace("\"schemaVersion\": 1", "\"schemaVersion\": \"1\""),
            raw.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"),
            raw.replace("\"price\": \"70000\"", "\"price\": 70000"),
            raw.replace("70000", "0"),
            raw.replace("KRW", "USD"),
            raw.replace("kiwoom-ticks", "kis-ticks"),
            raw.replace("\"sample\": true", "\"sample\": false"),
            raw.replace("000103", "000000"),
            raw.replace("20261207000001", "20261207000002"),
            raw.replace("+00:00", ""),
            raw.replace("50e4da37", "00e4da37"),
            raw.replace("quote.updated", "unknown.type"),
            raw.replace("\"price\": \"70000\"", "\"price\": \"60000\", \"price\": \"70000\"")
        }) {
            assertThrows(InvalidQuoteEvent.class, () -> decoder.decode(record(invalid)), invalid);
        }
    }

    @Test
    void routesKnownNonQuoteTypesWithoutChangingLatestQuote() throws Exception {
        assertEquals(
                DecodedEvent.Kind.BAR,
                decoder.decode(record(example().replace("quote.updated", "bar.updated")))
                        .kind());
        assertEquals(
                DecodedEvent.Kind.ALERT,
                decoder.decode(record(example().replace("quote.updated", "price.alert")))
                        .kind());
    }

    @Test
    void rejectsOversizedNullAndInvalidUtf8Messages() {
        assertThrows(InvalidQuoteEvent.class, () -> decoder.decode(record("x".repeat(1_048_577))));
        assertThrows(InvalidQuoteEvent.class, () -> decoder.decode(new EventRecord("x", 0, 0, null, null)));
        assertThrows(
                InvalidQuoteEvent.class,
                () -> decoder.decode(new EventRecord(
                        "imhear." + DATASET + ".derived.v1", 0, 0, "005930".getBytes(), new byte[] {(byte) 0xff})));
    }

    @Test
    void oversizedVersionCannotWrapAroundToV1() throws Exception {
        String raw = example().replace("\"schemaVersion\": 1", "\"schemaVersion\": 4294967297");
        assertThrows(InvalidQuoteEvent.class, () -> decoder.decode(record(raw)));
    }

    @Test
    void additionalDecimalsKeepTheirFullPrecisionInCollisionFingerprint() throws Exception {
        String first = example().replace("\"data\": {", "\"extra\": 1.00000000000000001, \"data\": {");
        String second = first.replace("1.00000000000000001", "1.00000000000000002");
        var a = decoder.decode(record(first));
        var b = decoder.decode(record(second));
        assertNotEquals(a.fingerprint(), b.fingerprint());
        assertTrue(a.canonical().contains("1.00000000000000001"));
        assertTrue(b.canonical().contains("1.00000000000000002"));
    }
}
