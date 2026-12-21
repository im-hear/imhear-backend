package com.imhear.backend.domain.market.events;

import com.imhear.backend.domain.market.config.MarketSettings;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.listener.MessageListener;
import org.springframework.util.backoff.FixedBackOff;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "market.quote-events.enabled", havingValue = "true")
@EnableConfigurationProperties(QuoteConsumerSettings.class)
public class QuoteConsumerConfiguration {
    @Bean(destroyMethod = "close")
    QuoteEventStore quoteEventStore(QuoteConsumerSettings settings, MarketSettings market) {
        requireKiwoom(market);
        return new QuoteEventStore(settings.dbUrl(), settings.dbUser(), settings.dbPassword());
    }

    @Bean
    QuoteEventProcessor quoteEventProcessor(QuoteEventStore store, MarketSettings market) {
        return new QuoteEventProcessor(new QuoteEventDecoder(market.dataset()), store);
    }

    @Bean
    KafkaMessageListenerContainer<byte[], byte[]> quoteEventContainer(
            QuoteConsumerSettings settings,
            MarketSettings market,
            QuoteEventProcessor processor,
            MeterRegistry meters) {
        return createContainer(settings, market, processor::process, meters);
    }

    public static KafkaMessageListenerContainer<byte[], byte[]> createContainer(
            QuoteConsumerSettings settings,
            MarketSettings market,
            Function<EventRecord, ProcessingResult> processor,
            MeterRegistry meters) {
        requireKiwoom(market);
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, settings.bootstrapServers());
        config.put(ConsumerConfig.GROUP_ID_CONFIG, settings.groupId());
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        config.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, false);
        config.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 1);
        config.put(ConsumerConfig.MAX_POLL_INTERVAL_MS_CONFIG, 60000);
        config.put(ConsumerConfig.DEFAULT_API_TIMEOUT_MS_CONFIG, 10000);
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        var properties = new ContainerProperties("imhear." + market.dataset() + ".derived.v1");
        properties.setAckMode(ContainerProperties.AckMode.RECORD);
        properties.setSyncCommits(true);
        properties.setPollTimeout(1000);
        properties.setShutdownTimeout(15000);
        properties.setMessageListener((MessageListener<byte[], byte[]>) record -> {
            Timer.Sample sample = Timer.start(meters);
            try {
                ProcessingResult result = processor.apply(new EventRecord(
                        record.topic(), record.partition(), record.offset(), record.key(), record.value()));
                meters.counter("market.quote.events", "result", result.name()).increment();
            } catch (RuntimeException failure) {
                meters.counter("market.quote.events", "result", "FAILED").increment();
                // The framework logs this exception, so never include payloads, SQL, or credentials.
                throw new QuoteEventRetryException();
            } finally {
                sample.stop(meters.timer("market.quote.events.duration"));
            }
        });
        var container = new KafkaMessageListenerContainer<byte[], byte[]>(
                new DefaultKafkaConsumerFactory<>(config), properties);
        container.setBeanName("quote-event-consumer");
        var errors = new DefaultErrorHandler(
                (record, error) -> {
                    throw new QuoteEventRetryException();
                },
                new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        errors.setClassifications(Map.of(Exception.class, true), true);
        errors.setAckAfterHandle(false);
        container.setCommonErrorHandler(errors);
        return container;
    }

    private static void requireKiwoom(MarketSettings market) {
        if (!market.provider().equals("kiwoom")) {
            throw new IllegalArgumentException("Quote events require an explicit Kiwoom dataset");
        }
    }

    private static final class QuoteEventRetryException extends RuntimeException {
        QuoteEventRetryException() {
            super("Quote event persistence failed; delivery will be retried");
        }
    }
}
