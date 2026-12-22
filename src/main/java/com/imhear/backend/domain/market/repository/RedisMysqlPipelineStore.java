package com.imhear.backend.domain.market.repository;

import com.imhear.backend.domain.market.domain.PreviousClose;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/** DATA 소유 테이블과 캐시를 읽기 전용으로 조회한다. */
public final class RedisMysqlPipelineStore implements PipelineStore, AutoCloseable {
    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;
    private final LettuceConnectionFactory redisFactory;
    private final StringRedisTemplate redis;
    private final boolean restFallback;
    private final boolean minuteHistory;

    public RedisMysqlPipelineStore(
            String dbUrl,
            String dbUser,
            String dbPassword,
            String redisHost,
            int redisPort,
            String redisUser,
            String redisPassword,
            int redisDatabase,
            boolean restFallback,
            boolean minuteHistory) {
        this.minuteHistory = minuteHistory;
        this.restFallback = restFallback;
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(dbUrl);
        config.setUsername(dbUser);
        config.setPassword(dbPassword);
        config.setReadOnly(true);
        config.setMaximumPoolSize(4);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(3000);
        config.setValidationTimeout(1000);
        config.setInitializationFailTimeout(-1);
        // DATA의 DATETIME 분봉 키가 호스트 시간대에 따라 달라지지 않게 한다.
        config.setConnectionInitSql("SET time_zone = '+00:00'");
        dataSource = new HikariDataSource(config);
        jdbc = new JdbcTemplate(dataSource);
        jdbc.setQueryTimeout(3);
        jdbc.setMaxRows(10081);
        var configuration = new RedisStandaloneConfiguration(redisHost, redisPort);
        configuration.setDatabase(redisDatabase);
        if (!redisUser.isBlank()) {
            configuration.setUsername(redisUser);
        }
        if (!redisPassword.isBlank()) {
            configuration.setPassword(redisPassword);
        }
        var client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofSeconds(2))
                .shutdownTimeout(Duration.ofMillis(100))
                .clientOptions(ClientOptions.builder()
                        .socketOptions(SocketOptions.builder()
                                .connectTimeout(Duration.ofSeconds(2))
                                .build())
                        .build())
                .build();
        redisFactory = new LettuceConnectionFactory(configuration, client);
        redisFactory.afterPropertiesSet();
        redisFactory.start();
        redis = new StringRedisTemplate(redisFactory);
        redis.afterPropertiesSet();
    }

    @Override
    public Optional<String> cachedQuote(String dataset, String symbol) {
        return Optional.ofNullable(
                (String) redis.opsForHash().get("imhear:quote:v1:" + dataset + ":" + symbol, "payload"));
    }

    @Override
    public Optional<String> persistedQuote(String dataset, String symbol) {
        Optional<String> tick = jdbc
                .query(
                        "SELECT payload FROM processing_latest WHERE dataset=? AND symbol=?",
                        (rs, index) -> rs.getString(1),
                        dataset,
                        symbol)
                .stream()
                .filter(java.util.Objects::nonNull)
                .findFirst();
        if (tick.isPresent() || !restFallback) {
            return tick;
        }
        return jdbc
                .query(
                        "SELECT payload FROM market_rest_quotes WHERE dataset=? AND symbol=?",
                        (rs, index) -> rs.getString(1),
                        dataset,
                        symbol)
                .stream()
                .findFirst();
    }

    @Override
    public Optional<PreviousClose> previousClose(String dataset, String symbol, LocalDate businessDate) {
        return jdbc
                .query(
                        """
                SELECT dataset, symbol, business_date, reference_date, price
                FROM processing_reference
                WHERE dataset = ? AND symbol = ? AND business_date = ?
                """,
                        (rs, index) -> new PreviousClose(
                                rs.getString("dataset"),
                                rs.getString("symbol"),
                                rs.getObject("business_date", LocalDate.class),
                                rs.getObject("reference_date", LocalDate.class),
                                rs.getBigDecimal("price")),
                        dataset,
                        symbol,
                        businessDate)
                .stream()
                .findFirst();
    }

    @Override
    public List<String> minuteBars(String dataset, String symbol, Instant start, Instant end) {
        if (minuteHistory && dataset.startsWith("live-kiwoom-")) {
            // Read one consistent snapshot. A late tick wins even after a REST repair.
            return jdbc.query(
                    """
                    SELECT minute, payload FROM processing_bars
                    WHERE dataset=? AND symbol=? AND minute>=? AND minute<?
                    UNION ALL
                    SELECT r.minute, r.payload FROM market_rest_bars r
                    WHERE r.dataset=? AND r.symbol=? AND r.minute>=? AND r.minute<?
                    AND NOT EXISTS (SELECT 1 FROM processing_bars t
                                    WHERE t.dataset=? AND t.symbol=? AND t.minute=r.minute)
                    ORDER BY minute LIMIT 10081
                    """,
                    (rs, index) -> rs.getString("payload"),
                    dataset,
                    symbol,
                    Timestamp.from(start),
                    Timestamp.from(end),
                    dataset,
                    symbol,
                    Timestamp.from(start),
                    Timestamp.from(end),
                    dataset,
                    symbol);
        }
        List<String> ticks = jdbc.query(
                "SELECT payload FROM processing_bars WHERE dataset=? AND symbol=? AND minute>=? AND minute<? ORDER BY minute LIMIT 10081",
                (rs, index) -> rs.getString(1),
                dataset,
                symbol,
                Timestamp.from(start),
                Timestamp.from(end));
        if (!ticks.isEmpty() || !restFallback) {
            return ticks;
        }
        // 원천이 다른 봉을 섞어 거래량을 이중 합산하지 않는다.
        return jdbc.query(
                "SELECT payload FROM market_rest_bars WHERE dataset=? AND symbol=? AND minute>=? AND minute<? ORDER BY minute LIMIT 10081",
                (rs, index) -> rs.getString(1),
                dataset,
                symbol,
                Timestamp.from(start),
                Timestamp.from(end));
    }

    public JdbcTemplate readOnlyJdbc() {
        return jdbc;
    }

    @Override
    public void close() {
        redisFactory.destroy();
        dataSource.close();
    }
}
