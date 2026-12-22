package com.imhear.backend.domain.notification.service;

import com.imhear.backend.domain.notification.dto.Inbox;
import com.imhear.backend.domain.notification.repository.NotificationStore;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class NotificationService {
    private final NotificationStore store;

    public NotificationService(NotificationStore store) {
        this.store = store;
    }

    public Inbox get(String owner) {
        return store.get(owner);
    }

    public void delete(String owner, String id) {
        store.delete(owner, id);
    }

    public void read(String owner, String id) {
        store.read(owner, id);
    }

    public void add(String owner, Inbox.NewRule rule) {
        validate(rule.symbol());
        switch (store.add(owner, rule)) {
            case DUPLICATE -> throw new BusinessException(NotificationError.DUPLICATE::code);
            case LIMIT -> throw new BusinessException(NotificationError.LIMIT::code);
            case CREATED -> {}
        }
    }

    public void update(String owner, Inbox.Settings settings) {
        if (settings.watched().stream().distinct().count() != settings.watched().size())
            throw new BusinessException(NotificationError.INVALID::code);
        settings.watched().forEach(NotificationService::validate);
        store.update(owner, settings);
    }

    private static void validate(String symbol) {
        if (!java.util.Set.of("005930", "000660", "035420", "005380", "035720", "373220")
                .contains(symbol)) throw new BusinessException(NotificationError.INVALID::code);
    }
}
