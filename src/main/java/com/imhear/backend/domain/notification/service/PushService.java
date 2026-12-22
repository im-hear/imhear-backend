package com.imhear.backend.domain.notification.service;

import com.imhear.backend.domain.notification.repository.PushStore;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class PushService {
    private final PushStore store;
    private final WebPush push;

    public PushService(PushStore store, WebPush push) {
        this.store = store;
        this.push = push;
    }

    public String publicKey() {
        return push.publicKey();
    }

    public boolean active(String owner, String endpoint) {
        return store.active(owner, validate(endpoint));
    }

    public void remove(String owner, String endpoint) {
        store.remove(owner, validate(endpoint));
    }

    private String validate(String endpoint) {
        if (!WebPush.allowed(endpoint)) throw new BusinessException(NotificationError.INVALID::code);
        return endpoint;
    }

    public void subscribe(String owner, String endpoint) {
        if (push.publicKey() == null) throw new BusinessException(NotificationError.PUSH_DISABLED::code);
        if (!store.register(owner, validate(endpoint))) throw new BusinessException(NotificationError.DEVICES::code);
    }
}
