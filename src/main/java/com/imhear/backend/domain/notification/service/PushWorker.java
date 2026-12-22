package com.imhear.backend.domain.notification.service;

import com.imhear.backend.domain.notification.repository.PushStore;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class PushWorker {
    private final WebPush push;
    private final PushStore store;

    public PushWorker(WebPush push, PushStore store) {
        this.push = push;
        this.store = store;
    }

    @Bean
    static ThreadPoolTaskScheduler taskScheduler() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(4);
        scheduler.setThreadNamePrefix("notification-");
        return scheduler;
    }
    // At most one external attempt per device/event. Never retry an ambiguous delivery.
    @Scheduled(fixedDelay = 5000)
    public void deliver() {
        if (push.publicKey() == null) return;
        for (var task : store.pending()) {
            if (!store.claim(task)) continue;
            try {
                int code = push.send(task.endpoint());
                if (code == 404 || code == 410) store.expire(task);
                else if (code < 200 || code >= 300)
                    LoggerFactory.getLogger(PushWorker.class).warn("Push rejected status={}", code);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (com.nimbusds.jose.JOSEException | java.io.IOException unavailable) {
                LoggerFactory.getLogger(PushWorker.class)
                        .warn(
                                "Push delivery failed type={}",
                                unavailable.getClass().getSimpleName());
            }
        }
    }
}
