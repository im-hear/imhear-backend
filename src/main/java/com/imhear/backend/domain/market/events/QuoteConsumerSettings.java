package com.imhear.backend.domain.market.events;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("market.quote-events")
public record QuoteConsumerSettings(
        String bootstrapServers, String groupId, String dbUrl, String dbUser, String dbPassword) {
    public QuoteConsumerSettings {
        if (bootstrapServers == null
                || bootstrapServers.isBlank()
                || groupId == null
                || !groupId.matches("[A-Za-z0-9._-]{1,128}")
                || dbUrl == null
                || !dbUrl.startsWith("jdbc:mysql://")
                || dbUser == null
                || dbUser.isBlank()
                || dbPassword == null) {
            throw new IllegalArgumentException("Explicit Kafka group and BE event database settings are required");
        }
    }

    @Override
    public String toString() {
        return "QuoteConsumerSettings[credentials redacted]";
    }
}
