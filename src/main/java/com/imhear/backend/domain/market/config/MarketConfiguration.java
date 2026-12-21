package com.imhear.backend.domain.market.config;

import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.repository.PipelineStore;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MarketSettings.class)
class MarketConfiguration {
    @Bean
    @ConditionalOnMissingBean
    Clock marketClock() {
        return Clock.systemUTC();
    }

    @Bean
    @ConditionalOnProperty(name = "market.pipeline.enabled", havingValue = "false", matchIfMissing = true)
    PipelineStore disconnectedPipeline() {
        return new PipelineStore() {
            public Optional<String> cachedQuote(String dataset, String symbol) {
                return Optional.empty();
            }

            public Optional<String> persistedQuote(String dataset, String symbol) {
                throw MarketFailure.unavailable();
            }

            public List<String> minuteBars(String dataset, String symbol, Instant start, Instant end) {
                throw MarketFailure.unavailable();
            }
        };
    }
}
