package com.imhear.backend.domain.notification.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.notification.dto.Inbox;
import com.imhear.backend.domain.notification.service.NotificationService;
import com.imhear.backend.domain.notification.service.Problem;
import com.imhear.backend.global.error.*;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/notifications")
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class NotificationController {
    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @Bean
    static ApiProblemCatalog notificationProblems() {
        return ApiProblemCatalog.of(Problem.values());
    }

    @GetMapping
    public ResponseEntity<Inbox> inbox(@AuthenticationPrincipal MemberIdentity member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(member.memberId()));
    }

    @PostMapping("/rules")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@AuthenticationPrincipal MemberIdentity member, @Valid @RequestBody Inbox.NewRule rule) {
        service.add(member.memberId(), rule);
    }

    @DeleteMapping("/rules/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal MemberIdentity member, @PathVariable UUID id) {
        service.delete(member.memberId(), id.toString());
    }

    @PutMapping("/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal MemberIdentity member, @Valid @RequestBody Inbox.Settings settings) {
        service.update(member.memberId(), settings);
    }

    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@AuthenticationPrincipal MemberIdentity member, @RequestBody JsonNode request) {
        var id = request.get("id");
        if (request.size() != 1
                || id == null
                || !(id.isNull()
                        || id.isString() && id.asString().matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")))
            throw new BusinessException(Problem.INVALID::code);
        service.read(member.memberId(), id.isNull() ? null : id.asString());
    }
}
