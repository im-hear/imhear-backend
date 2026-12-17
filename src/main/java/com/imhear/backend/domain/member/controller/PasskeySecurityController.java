package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.service.PasskeyService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/v1/members/security/recovery-codes")
@ConditionalOnProperty(
        name = {"member.enabled", "member.passkeys.enabled"},
        havingValue = "true")
public class PasskeySecurityController {
    private final PasskeyService passkeys;
    private final MemberTokenCookies cookies;
    private final ObjectMapper json;

    public PasskeySecurityController(PasskeyService passkeys, MemberTokenCookies cookies, ObjectMapper json) {
        this.passkeys = passkeys;
        this.cookies = cookies;
        this.json = json;
    }

    @PostMapping("/options")
    @Operation(summary = "복구 코드 재발급을 위한 현재 회원의 패스키 재인증 옵션")
    public ResponseEntity<PasskeyResponses.Options> options(
            @AuthenticationPrincipal MemberIdentity member, HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(passkeys.recoveryCodeOptions(
                        member.memberId(), cookies.browserProof(request), request.getRemoteAddr()));
    }

    @PostMapping("/confirm")
    @Operation(summary = "기기 재인증 후 복구 코드 재발급 및 이전 로그인 폐기")
    public ResponseEntity<PasskeyResponses.Enrollment> confirm(
            @AuthenticationPrincipal MemberIdentity member,
            @Valid @RequestBody PasskeyRequests.Finish input,
            HttpServletRequest request,
            HttpServletResponse response) {
        var result = passkeys.renewCodes(
                member.memberId(),
                cookies.browserProof(request),
                input.ceremonyId(),
                json.writeValueAsString(input.credential()),
                cookies.refresh(request),
                request.getRemoteAddr());
        cookies.write(result.tokens(), response);
        cookies.clearCsrf(request, response);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new PasskeyResponses.Enrollment(TokenResponse.from(result.tokens()), result.recoveryCodes()));
    }
}
