package com.imhear.backend.domain.notification.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.notification.repository.PushStore;
import com.imhear.backend.domain.notification.service.WebPush;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications/push")
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class PushController {
    private final PushStore store;
    private final WebPush push;

    public PushController(PushStore store, WebPush push) {
        this.store = store;
        this.push = push;
    }

    public record Config(boolean enabled, String publicKey) {}

    public record Status(boolean subscribed) {}

    public record Device(String endpoint) {
        String validated() {
            if (!WebPush.allowed(endpoint)) throw new BusinessException(NotificationController.Problem.INVALID::code);
            return endpoint;
        }

        @Override
        public String toString() {
            return "Device[redacted]";
        }
    }

    @GetMapping
    public ResponseEntity<Config> config() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new Config(push.publicKey() != null, push.publicKey()));
    }

    @PostMapping("/status")
    public Status status(@AuthenticationPrincipal MemberIdentity member, @RequestBody Device device) {
        return new Status(store.active(member.memberId(), device.validated()));
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribe(@AuthenticationPrincipal MemberIdentity member, @RequestBody Device device) {
        if (push.publicKey() == null) throw new BusinessException(NotificationController.Problem.PUSH_DISABLED::code);
        if (!store.register(member.memberId(), device.validated()))
            throw new BusinessException(NotificationController.Problem.DEVICES::code);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsubscribe(@AuthenticationPrincipal MemberIdentity member, @RequestBody Device device) {
        store.remove(member.memberId(), device.validated());
    }
}
