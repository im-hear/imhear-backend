package com.imhear.backend.domain.market.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("market.pipeline")
public record MarketSettings(String dataset, long maxAgeSeconds, boolean allowReplay) {
    public String provider() {
        return dataset.startsWith("live-kiwoom-") || dataset.startsWith("replay-kiwoom-") ? "kiwoom" : "kis";
    }

    public MarketSettings {
        if (dataset == null
                || !dataset.matches("live-(kiwoom-)?(paper|real)|replay-[a-z0-9_-]{1,48}")
                || (dataset.startsWith("replay-") && !allowReplay)
                || maxAgeSeconds < 1
                || maxAgeSeconds > 86400) {
            throw new IllegalArgumentException("Invalid market dataset/freshness configuration");
        }
    }
}
