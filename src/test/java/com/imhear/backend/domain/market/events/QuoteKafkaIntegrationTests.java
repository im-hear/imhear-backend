package com.imhear.backend.domain.market.events;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.market.config.MarketSettings;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.admin.*;
import org.apache.kafka.clients.producer.*;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;

@EnabledIfEnvironmentVariable(named = "PIPELINE_INTEGRATION", matches = "true")
class QuoteKafkaIntegrationTests {
    String dataset, topic, group, schema, url;
    QuoteEventStore store;
    QuoteEventProcessor processor;
    KafkaMessageListenerContainer<byte[], byte[]> container;
    Admin admin;
    KafkaProducer<byte[], byte[]> producer;
    QuoteConsumerSettings settings;
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    @BeforeEach
    void setup() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        schema = "be17_kafka_" + suffix;
        dataset = "replay-kiwoom-kafka-" + suffix.substring(0, 12);
        topic = "imhear." + dataset + ".derived.v1";
        group = "be17-" + suffix;
        try (var db = DriverManager.getConnection("jdbc:mysql://127.0.0.1:13306/", "root", "local-root-only");
                var sql = db.createStatement()) {
            sql.execute("CREATE DATABASE " + schema);
        }
        url = "jdbc:mysql://127.0.0.1:13306/" + schema
                + "?connectionTimeZone=UTC&connectTimeout=2000&socketTimeout=3000";
        store = new QuoteEventStore(url, "root", "local-root-only");
        processor = new QuoteEventProcessor(new QuoteEventDecoder(dataset), store);
        settings = new QuoteConsumerSettings("127.0.0.1:19092", group, url, "root", "local-root-only");
        admin = Admin.create(Map.of("bootstrap.servers", "127.0.0.1:19092"));
        admin.createTopics(List.of(new NewTopic(topic, 1, (short) 1))).all().get(10, TimeUnit.SECONDS);
        producer = new KafkaProducer<>(Map.of(
                "bootstrap.servers",
                "127.0.0.1:19092",
                "key.serializer",
                ByteArraySerializer.class,
                "value.serializer",
                ByteArraySerializer.class,
                "acks",
                "all"));
    }

    @AfterEach
    void cleanup() throws Exception {
        if (container != null) {
            container.stop();
        }
        if (producer != null) {
            producer.close(Duration.ofSeconds(3));
        }
        if (admin != null) {
            admin.deleteTopics(List.of(topic)).all().get(10, TimeUnit.SECONDS);
            admin.close(Duration.ofSeconds(3));
        }
        if (store != null) {
            store.close();
        }
        try (var db = DriverManager.getConnection("jdbc:mysql://127.0.0.1:13306/", "root", "local-root-only");
                var sql = db.createStatement()) {
            sql.execute("DROP DATABASE " + schema);
        }
        meters.close();
    }

    void start(java.util.function.Function<EventRecord, ProcessingResult> handler) throws Exception {
        container = QuoteConsumerConfiguration.createContainer(
                settings, new MarketSettings(dataset, 30, true), handler, meters);
        container.start();
        await(() -> container.getAssignedPartitions() != null
                && !container.getAssignedPartitions().isEmpty());
    }

    String message() throws Exception {
        String source = "40ae839bef109deb231c29f46e51991ebcd50384ac9128786a1b36d3334d7076";
        return QuoteEventDecoderTests.example()
                .replace(QuoteEventDecoderTests.DATASET, dataset)
                .replace(
                        "50e4da37ca6a9869ebe60365abcb67c0d13a2500aa1b25cd62c0322c204976a6",
                        QuoteEventDecoder.sha256(
                                (dataset + ":005930:quote.updated:" + source).getBytes(StandardCharsets.UTF_8)));
    }

    void send(String payload) throws Exception {
        producer.send(new ProducerRecord<>(
                        topic, "005930".getBytes(StandardCharsets.UTF_8), payload.getBytes(StandardCharsets.UTF_8)))
                .get(10, TimeUnit.SECONDS);
    }

    long committed() {
        try {
            var offsets = admin.listConsumerGroupOffsets(group)
                    .partitionsToOffsetAndMetadata()
                    .get(5, TimeUnit.SECONDS);
            var value = offsets.get(new TopicPartition(topic, 0));
            return value == null ? 0 : value.offset();
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(100);
        }
        fail("Timed out waiting for integration condition");
    }

    void sql(String command) throws Exception {
        try (var db = DriverManager.getConnection(url, "root", "local-root-only");
                var st = db.createStatement()) {
            st.execute(command);
        }
    }

    @Test
    void committedStateSurvivesDeliveryRetryAndConsumerRestart() throws Exception {
        AtomicBoolean crashWindow = new AtomicBoolean(true);
        start(record -> {
            var result = processor.process(record);
            if (crashWindow.getAndSet(false)) {
                throw new IllegalStateException("simulated post-commit interruption");
            }
            return result;
        });
        send(message());
        await(() -> committed() == 1);
        assertEquals(1, store.pendingChanges(10).size());
        container.stop();
        store.close();
        store = new QuoteEventStore(url, "root", "local-root-only");
        processor = new QuoteEventProcessor(new QuoteEventDecoder(dataset), store);
        start(processor::process);
        send(message());
        send(message().replace("70000", "80000"));
        send("invalid-json");
        send(message().replace("quote.updated", "bar.updated"));
        send(message().replace("quote.updated", "price.alert"));
        await(() -> committed() == 6);
        assertEquals("70000", store.latest(dataset, "005930").orElseThrow().price());
        assertEquals(1, store.pendingChanges(10).size());
        assertEquals(
                1,
                meters.get("market.quote.events")
                        .tag("result", "DEFERRED_BAR")
                        .counter()
                        .count());
    }

    @Test
    void databaseFailureCannotCommitOffsetAndRecoversAfterRepair() throws Exception {
        sql("RENAME TABLE be_quote_seen TO unavailable_seen");
        start(processor::process);
        send(message());
        await(() -> meters.find("market.quote.events").tag("result", "FAILED").counter() != null
                && meters.get("market.quote.events")
                                .tag("result", "FAILED")
                                .counter()
                                .count()
                        >= 2);
        assertEquals(0, committed());
        assertTrue(store.latest(dataset, "005930").isEmpty());
        sql("RENAME TABLE unavailable_seen TO be_quote_seen");
        await(() -> committed() == 1);
        assertEquals("70000", store.latest(dataset, "005930").orElseThrow().price());
    }
}
