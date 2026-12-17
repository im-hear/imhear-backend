package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(name = "member.enabled", havingValue = "false", matchIfMissing = true)
public class UnavailableAuthenticationController {
    @PostMapping({
        "/api/v1/auth/password/signup",
        "/api/v1/auth/password/login",
        "/api/v1/auth/password/reset",
        "/api/v1/auth/passkeys/email",
        "/api/v1/auth/passkeys/email/confirm",
        "/api/v1/auth/passkeys/signup/options",
        "/api/v1/auth/passkeys/recover/options",
        "/api/v1/auth/passkeys/register",
        "/api/v1/auth/passkeys/login/options",
        "/api/v1/auth/passkeys/login",
        "/api/v1/auth/register",
        "/api/v1/auth/login",
        "/api/v1/auth/refresh",
        "/api/v1/auth/logout",
        "/api/v1/auth/logout-all",
        "/api/v1/auth/email-verifications",
        "/api/v1/auth/email-verifications/confirm"
    })
    public void unavailable() {
        throw new BusinessException(MemberError.AUTH_NOT_ENABLED);
    }

    @GetMapping("/api/v1/auth/passkeys/flow")
    public void unavailableFlow() {
        throw new BusinessException(MemberError.AUTH_NOT_ENABLED);
    }
}
