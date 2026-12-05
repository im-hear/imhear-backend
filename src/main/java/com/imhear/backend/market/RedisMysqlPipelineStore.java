package com.imhear.backend.market;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/** DATA 소유 테이블과 캐시를 읽기 전용으로 조회한다. */
final class RedisMysqlPipelineStore implements PipelineStore, AutoCloseable {
    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;
    private final LettuceConnectionFactory redisFactory;
    private final StringRedisTemplate redis;

    RedisMysqlPipelineStore(
            String dbUrl,
            String dbUser,
            String dbPassword,
            String redisHost,
            int redisPort,
            String redisUser,
            String redisPassword,
            int redisDatabase) {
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
        return jdbc
                .query(
                        "SELECT payload FROM processing_latest WHERE dataset=? AND symbol=?",
                        (rs, index) -> rs.getString(1),
                        dataset,
                        symbol)
                .stream()
                .filter(java.util.Objects::nonNull)
                .findFirst();
    }

    @Override
    public List<String> minuteBars(String dataset, String symbol, Instant start, Instant end) {
        return jdbc.query(
                "SELECT payload FROM processing_bars WHERE dataset=? AND symbol=? AND minute>=? AND minute<? ORDER BY minute LIMIT 10081",
                (rs, index) -> rs.getString(1),
                dataset,
                symbol,
                Timestamp.from(start),
                Timestamp.from(end));
    }

    @Override
    public void close() {
        redisFactory.destroy();
        dataSource.close();
    }
}
