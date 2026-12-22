package com.imhear.backend.domain.notification.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.notification.dto.Inbox;
import com.imhear.backend.domain.notification.repository.NotificationStore;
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
    private final NotificationStore store;

    public NotificationController(NotificationStore store) {
        this.store = store;
    }

    enum Problem implements ApiProblemType {
        DEVICES(HttpStatus.CONFLICT, "등록 기기가 10개를 넘을 수 없어요."),
        PUSH_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "푸시 알림을 사용할 수 없어요."),
        INVALID(HttpStatus.BAD_REQUEST, "알림 설정을 확인해 주세요."),
        LIMIT(HttpStatus.CONFLICT, "목표가 알림은 최대 20개까지 등록할 수 있어요."),
        DUPLICATE(HttpStatus.CONFLICT, "이미 등록한 목표가 알림이에요.");
        private final HttpStatus status;
        private final String detail;

        Problem(HttpStatus status, String detail) {
            this.status = status;
            this.detail = detail;
        }

        public String code() {
            return "NOTIFICATION_" + name();
        }

        public HttpStatus status() {
            return status;
        }

        public String detail() {
            return detail;
        }

        public boolean retryable() {
            return false;
        }
    }

    @Bean
    static ApiProblemCatalog notificationProblems() {
        return ApiProblemCatalog.of(Problem.values());
    }

    @GetMapping
    public ResponseEntity<Inbox> inbox(@AuthenticationPrincipal MemberIdentity member) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(store.get(member.memberId()));
    }

    @PostMapping("/rules")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(@AuthenticationPrincipal MemberIdentity member, @Valid @RequestBody Inbox.NewRule rule) {
        validate(rule.symbol());
        switch (store.add(member.memberId(), rule)) {
            case DUPLICATE -> throw new BusinessException(Problem.DUPLICATE::code);
            case LIMIT -> throw new BusinessException(Problem.LIMIT::code);
            case CREATED -> {}
        }
    }

    @DeleteMapping("/rules/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal MemberIdentity member, @PathVariable UUID id) {
        store.delete(member.memberId(), id.toString());
    }

    @PutMapping("/settings")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal MemberIdentity member, @Valid @RequestBody Inbox.Settings settings) {
        if (settings.watched().stream().distinct().count() != settings.watched().size())
            throw new BusinessException(Problem.INVALID::code);
        settings.watched().forEach(NotificationController::validate);
        store.update(member.memberId(), settings);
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
        store.read(member.memberId(), id.isNull() ? null : id.asString());
    }

    private static void validate(String symbol) {
        if (!java.util.Set.of("005930", "000660", "035420", "005380", "035720", "373220")
                .contains(symbol)) throw new BusinessException(Problem.INVALID::code);
    }
}
