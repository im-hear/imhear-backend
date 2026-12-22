package com.imhear.backend.domain.notification.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.notification.service.PushService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications/push")
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class PushController {
    private final PushService service;

    public PushController(PushService service) {
        this.service = service;
    }

    public record Config(boolean enabled, String publicKey) {}

    public record Status(boolean subscribed) {}

    public record Device(String endpoint) {
        @Override
        public String toString() {
            return "Device[redacted]";
        }
    }

    @GetMapping
    public ResponseEntity<Config> config() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new Config(service.publicKey() != null, service.publicKey()));
    }

    @PostMapping("/status")
    public Status status(@AuthenticationPrincipal MemberIdentity member, @RequestBody Device device) {
        return new Status(service.active(member.memberId(), device.endpoint()));
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void subscribe(@AuthenticationPrincipal MemberIdentity member, @RequestBody Device device) {
        service.subscribe(member.memberId(), device.endpoint());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsubscribe(@AuthenticationPrincipal MemberIdentity member, @RequestBody Device device) {
        service.remove(member.memberId(), device.endpoint());
    }
}
