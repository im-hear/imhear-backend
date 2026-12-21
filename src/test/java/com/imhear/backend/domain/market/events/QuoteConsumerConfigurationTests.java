package com.imhear.backend.domain.market.events;

import static org.junit.jupiter.api.Assertions.*;

import com.imhear.backend.domain.market.config.MarketSettings;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class QuoteConsumerConfigurationTests {
    @Test
    void consumerIsDisabledWithoutExplicitOptIn() {
        new ApplicationContextRunner()
                .withUserConfiguration(QuoteConsumerConfiguration.class)
                .run(context -> {
                    assertFalse(context.containsBean("quoteEventStore"));
                    assertFalse(context.containsBean("quoteEventContainer"));
                });
    }

    @Test
    void rejectsMissingGroupAndNonKiwoomDataset() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new QuoteConsumerSettings("localhost:19092", "", "jdbc:mysql://localhost/db", "user", "pw"));
        var settings =
                new QuoteConsumerSettings("localhost:19092", "be-quotes", "jdbc:mysql://localhost/db", "user", "pw");
        assertThrows(
                IllegalArgumentException.class,
                () -> QuoteConsumerConfiguration.createContainer(
                        settings,
                        new MarketSettings("live-paper", 30, false),
                        record -> ProcessingResult.APPLIED,
                        new SimpleMeterRegistry()));
    }
}
