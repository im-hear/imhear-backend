package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.service.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@SecurityRequirement(name = "csrf")
@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(
        name = {"member.enabled", "member.password-enabled"},
        havingValue = "true")
public class AuthenticationController {
    private final AuthenticationService authentication;
    private final MemberTokenService tokens;
    private final MemberTokenCookies cookies;

    public AuthenticationController(
            AuthenticationService authentication, MemberTokenService tokens, MemberTokenCookies cookies) {
        this.authentication = authentication;
        this.tokens = tokens;
        this.cookies = cookies;
    }

    @PostMapping("/register")
    @Operation(summary = "이메일 회원가입 및 인증 메일 발송")
    public ResponseEntity<Void> register(
            @Valid @RequestBody MemberRequests.Register input, HttpServletRequest request) {
        authentication.register(
                input.email(),
                input.displayName(),
                input.password(),
                input.investmentProfileConsent(),
                request.getRemoteAddr(),
                cookies.browserProof(request));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/email-verifications")
    @Operation(summary = "인증 메일 재발급")
    public ResponseEntity<Void> resend(
            @Valid @RequestBody MemberRequests.EmailRequest input, HttpServletRequest request) {
        authentication.resend(input.email(), request.getRemoteAddr(), cookies.browserProof(request));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/email-verifications/confirm")
    @Operation(summary = "이메일 인증 및 비밀번호 확정")
    public ResponseEntity<Void> verify(@Valid @RequestBody MemberRequests.Verify input, HttpServletRequest request) {
        authentication.verify(input.token(), input.password(), request.getRemoteAddr(), cookies.browserProof(request));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/login")
    @Operation(summary = "이메일 로그인 및 Access Token·Refresh 쿠키 발급")
    public ResponseEntity<TokenResponse> login(
            @Valid @RequestBody MemberRequests.Login input, HttpServletRequest request, HttpServletResponse response) {
        var issued = tokens.login(
                authentication.authenticate(input.email(), input.password(), request.getRemoteAddr()),
                cookies.refresh(request));
        cookies.write(issued, response);
        cookies.clearCsrf(request, response);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(TokenResponse.from(issued));
    }
}
