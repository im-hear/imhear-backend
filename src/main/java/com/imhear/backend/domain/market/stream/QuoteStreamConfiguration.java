package com.imhear.backend.domain.market.stream;

import com.imhear.backend.domain.market.config.MarketSettings;
import com.imhear.backend.domain.market.events.QuoteEventStore;
import com.imhear.backend.domain.market.service.MarketService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.servlet.config.annotation.AsyncSupportConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "market.quote-stream.enabled", havingValue = "true")
@EnableConfigurationProperties(QuoteStreamSettings.class)
class QuoteStreamConfiguration {
    @Bean
    QuoteStreamHub quoteStreamHub(QuoteStreamSettings settings, MarketSettings market) {
        if (!market.provider().equals("kiwoom"))
            throw new IllegalArgumentException("Quote stream requires Kiwoom dataset");
        return new QuoteStreamHub(settings.maxConnections(), settings.bufferSize());
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    QuoteOutboxDispatcher quoteOutboxDispatcher(
            QuoteEventStore store, QuoteStreamHub hub, MarketSettings market, Clock clock, MeterRegistry metrics) {
        return new QuoteOutboxDispatcher(store, hub, market, clock, metrics);
    }

    @Bean(destroyMethod = "close")
    QuoteStreamService quoteStreamService(
            QuoteStreamHub hub,
            QuoteOutboxDispatcher dispatcher,
            MarketService market,
            QuoteStreamSettings settings,
            JsonMapper json,
            MeterRegistry metrics) {
        return new QuoteStreamService(hub, dispatcher, market, settings, json, metrics);
    }

    @Bean
    ThreadPoolTaskExecutor quoteStreamExecutor(QuoteStreamSettings settings) {
        var executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("quote-stream-");
        executor.setCorePoolSize(0);
        executor.setMaxPoolSize(settings.maxConnections());
        executor.setQueueCapacity(0);
        executor.setWaitForTasksToCompleteOnShutdown(false);
        return executor;
    }

    @Bean
    WebMvcConfigurer quoteStreamAsyncConfigurer(
            ThreadPoolTaskExecutor quoteStreamExecutor, QuoteStreamSettings settings) {
        return new WebMvcConfigurer() {
            @Override
            public void configureAsyncSupport(AsyncSupportConfigurer configurer) {
                configurer.setTaskExecutor(quoteStreamExecutor);
                configurer.setDefaultTimeout(settings.lifetimeMillis() + 1000);
            }
        };
    }
}
