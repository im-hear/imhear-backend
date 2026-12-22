package com.imhear.backend.domain.notification.service;

import com.imhear.backend.domain.market.exception.MarketFailure;
import com.imhear.backend.domain.market.service.MarketService;
import com.imhear.backend.domain.notification.repository.NotificationStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;

@Component
@EnableScheduling
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class NotificationWorker {
    private final NotificationStore store;
    private final MarketService market;

    public NotificationWorker(NotificationStore store, MarketService market) {
        this.store = store;
        this.market = market;
    }

    @Scheduled(fixedDelay = 5000)
    public void orders() {
        store.orders();
    }

    @Scheduled(fixedDelay = 5000)
    public void prices() {
        for (String symbol : store.symbols()) {
            try {
                var q = market.snapshot(symbol);
                if (!q.sample()
                        && "kiwoom-ticks".equals(q.source())
                        && "fresh".equals(q.status())
                        && q.asOf() != null
                        && symbol.equals(q.symbol())) {
                    store.trigger(symbol, Long.parseLong(q.price()), q.asOf());
                }
            } catch (MarketFailure unavailable) {
                // Leave this rule armed until a fresh persisted quote is available.
            }
        }
    }
}
