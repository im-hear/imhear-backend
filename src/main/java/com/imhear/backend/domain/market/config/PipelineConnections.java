package com.imhear.backend.domain.market.config;

import com.imhear.backend.domain.market.repository.DailyBarRepository;
import com.imhear.backend.domain.market.repository.RedisMysqlPipelineStore;
import com.imhear.backend.domain.market.repository.StockCatalogRepository;
import com.imhear.backend.domain.market.service.StockCatalogService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "market.pipeline.enabled", havingValue = "true")
class PipelineConnections {
    @Bean
    StockCatalogService stockCatalogService(RedisMysqlPipelineStore store) {
        return new StockCatalogService(new StockCatalogRepository(store.readOnlyJdbc()));
    }

    @Bean
    DailyBarRepository dailyBarRepository(RedisMysqlPipelineStore store) {
        return new DailyBarRepository(store.readOnlyJdbc());
    }

    @Bean
    RedisMysqlPipelineStore connectedPipeline(
            @Value("${market.pipeline.db-url}") String dbUrl,
            @Value("${market.pipeline.db-user}") String dbUser,
            @Value("${market.pipeline.db-password}") String dbPassword,
            @Value("${market.pipeline.redis-host}") String redisHost,
            @Value("${market.pipeline.redis-port}") int redisPort,
            @Value("${market.pipeline.redis-user}") String redisUser,
            @Value("${market.pipeline.redis-password}") String redisPassword,
            @Value("${market.pipeline.redis-database}") int redisDatabase,
            @Value("${market.pipeline.rest-fallback-enabled:false}") boolean restFallback,
            @Value("${market.pipeline.minute-history-enabled:false}") boolean minuteHistory) {
        return new RedisMysqlPipelineStore(
                dbUrl,
                dbUser,
                dbPassword,
                redisHost,
                redisPort,
                redisUser,
                redisPassword,
                redisDatabase,
                restFallback,
                minuteHistory);
    }
}
