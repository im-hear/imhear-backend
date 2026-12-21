package com.imhear.backend.domain.market.stream;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("market.quote-stream")
public record QuoteStreamSettings(
        @DefaultValue("128") int maxConnections,
        @DefaultValue("128") int bufferSize,
        @DefaultValue("15000") long heartbeatMillis,
        @DefaultValue("300000") long lifetimeMillis,
        @DefaultValue("10000") long writeTimeoutMillis,
        @DefaultValue("single-gateway") String deployment) {
    public QuoteStreamSettings {
        if (maxConnections < 1
                || maxConnections > 256
                || bufferSize < 2
                || bufferSize > 1024
                || heartbeatMillis < 100
                || heartbeatMillis > 30000
                || lifetimeMillis < 1000
                || lifetimeMillis > 900000
                || writeTimeoutMillis < 100
                || writeTimeoutMillis > 30000
                || !"single-gateway".equals(deployment)) {
            throw new IllegalArgumentException("Invalid quote stream configuration");
        }
    }
}
