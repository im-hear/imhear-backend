package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.service.PasskeyService;
import com.imhear.backend.global.error.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/v1/auth/passkeys")
@ConditionalOnProperty(
        name = {"member.enabled", "member.passkeys.enabled"},
        havingValue = "true")
public class PasskeyController {
    private final PasskeyService service;
    private final MemberTokenCookies tokens;
    private final boolean secure;
    private final ObjectMapper json;

    public PasskeyController(
            PasskeyService service,
            MemberTokenCookies tokens,
            @Value("${member.cookie-secure:true}") boolean secure,
            ObjectMapper json) {
        this.service = service;
        this.tokens = tokens;
        this.secure = secure;
        this.json = json;
    }

    @PostMapping("/email")
    @SecurityRequirement(name = "csrf")
    @Operation(summary = "가입·복구 이메일 확인 링크 발송")
    public ResponseEntity<Void> email(@Valid @RequestBody PasskeyRequests.Email input, HttpServletRequest request) {
        service.email(input.email(), input.purpose() == PasskeyRequests.Purpose.RECOVER, request.getRemoteAddr());
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/email/confirm")
    @SecurityRequirement(name = "csrf")
    @Operation(summary = "명시적 이메일 확인 및 한시적 가입·복구 권한 발급")
    public ResponseEntity<PasskeyResponses.Flow> confirm(
            @Valid @RequestBody PasskeyRequests.Confirm input,
            HttpServletRequest request,
            HttpServletResponse response) {
        var result = service.confirm(input.token(), request.getRemoteAddr());
        cookie(response, result.cookie(), Duration.ofMinutes(10));
        return ok(result.flow());
    }

    @GetMapping("/flow")
    @Operation(summary = "현재 브라우저의 이메일 확인 상태 조회")
    public ResponseEntity<PasskeyResponses.Flow> flow(HttpServletRequest request) {
        return ok(service.flow(flowCookie(request)));
    }

    @PostMapping("/signup/options")
    @SecurityRequirement(name = "csrf")
    @Operation(summary = "약관 동의 후 패스키 가입 옵션 발급")
    public ResponseEntity<PasskeyResponses.Options> signup(
            @Valid @RequestBody PasskeyRequests.Signup input, HttpServletRequest request) {
        return ok(service.signup(
                flowCookie(request), input.displayName(), input.investmentProfileConsent(), request.getRemoteAddr()));
    }

    @PostMapping("/recover/options")
    @SecurityRequirement(name = "csrf")
    @Operation(summary = "복구 코드 확인 후 대체 패스키 등록 옵션 발급")
    public ResponseEntity<PasskeyResponses.Options> recover(
            @Valid @RequestBody PasskeyRequests.Recover input, HttpServletRequest request) {
        return ok(service.recovery(flowCookie(request), input.recoveryCode(), request.getRemoteAddr()));
    }

    @PostMapping("/register")
    @SecurityRequirement(name = "csrf")
    @Operation(summary = "패스키 등록 완료·로그인·복구 코드 일회 발급")
    public ResponseEntity<PasskeyResponses.Enrollment> register(
            @Valid @RequestBody PasskeyRequests.Finish input,
            HttpServletRequest request,
            HttpServletResponse response) {
        var result = service.enroll(
                flowCookie(request),
                input.ceremonyId(),
                json.writeValueAsString(input.credential()),
                tokens.refresh(request),
                request.getRemoteAddr());
        tokens.write(result.tokens(), response);
        tokens.clearCsrf(request, response);
        cookie(response, "", Duration.ZERO);
        return ok(new PasskeyResponses.Enrollment(TokenResponse.from(result.tokens()), result.recoveryCodes()));
    }

    @PostMapping("/login/options")
    @SecurityRequirement(name = "csrf")
    @Operation(summary = "이메일 입력 없는 패스키 로그인 옵션 발급")
    public ResponseEntity<PasskeyResponses.Options> loginOptions(HttpServletRequest request) {
        return ok(service.loginOptions(tokens.browserProof(request), request.getRemoteAddr()));
    }

    @PostMapping("/login")
    @SecurityRequirement(name = "csrf")
    @Operation(summary = "패스키 서명 검증 후 JWT 로그인")
    public ResponseEntity<TokenResponse> login(
            @Valid @RequestBody PasskeyRequests.Finish input,
            HttpServletRequest request,
            HttpServletResponse response) {
        var result = service.login(
                tokens.browserProof(request),
                input.ceremonyId(),
                json.writeValueAsString(input.credential()),
                tokens.refresh(request),
                request.getRemoteAddr());
        tokens.write(result, response);
        tokens.clearCsrf(request, response);
        return ok(TokenResponse.from(result));
    }

    private String flowCookie(HttpServletRequest request) {
        String found = null;
        if (request.getCookies() != null)
            for (var cookie : request.getCookies())
                if (cookie.getName().equals(cookieName())) {
                    if (found != null) throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
                    found = cookie.getValue();
                }
        if (found == null || !found.matches("[A-Za-z0-9_-]{43}"))
            throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        return found;
    }

    private String cookieName() {
        return secure ? "__Host-IMHEAR_FLOW" : "IMHEAR_FLOW";
    }

    private void cookie(HttpServletResponse response, String value, Duration ttl) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(cookieName(), value)
                        .httpOnly(true)
                        .secure(secure)
                        .sameSite("Strict")
                        .path("/")
                        .maxAge(ttl)
                        .build()
                        .toString());
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
