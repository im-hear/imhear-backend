package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.service.EmailPasswordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth/password")
@SecurityRequirement(name = "csrf")
@ConditionalOnProperty(
        name = {"member.enabled", "member.passkeys.enabled"},
        havingValue = "true")
public class EmailPasswordController {
    private final EmailPasswordService service;
    private final MemberTokenCookies tokens;
    private final boolean secure;

    public EmailPasswordController(
            EmailPasswordService service,
            MemberTokenCookies tokens,
            @Value("${member.cookie-secure:true}") boolean secure) {
        this.service = service;
        this.tokens = tokens;
        this.secure = secure;
    }

    @PostMapping("/signup")
    @Operation(summary = "이메일 확인·필수 동의 후 비밀번호로 회원가입 완료")
    public ResponseEntity<TokenResponse> signup(
            @Valid @RequestBody PasswordRequests.Signup input,
            HttpServletRequest request,
            HttpServletResponse response) {
        var issued = service.signup(
                MemberFlowCookies.read(request, secure), input, tokens.refresh(request), request.getRemoteAddr());
        MemberFlowCookies.write(response, secure, "", Duration.ZERO);
        return signedIn(issued, request, response);
    }

    @PostMapping("/login")
    @Operation(summary = "이메일·비밀번호 로그인 (패스키 등록 없이 가능)")
    public ResponseEntity<TokenResponse> login(
            @Valid @RequestBody MemberRequests.Login input, HttpServletRequest request, HttpServletResponse response) {
        return signedIn(
                service.login(input.email(), input.password(), tokens.refresh(request), request.getRemoteAddr()),
                request,
                response);
    }

    @PostMapping("/reset")
    @Operation(summary = "이메일 확인 후 비밀번호 재설정·기존 로그인 폐기 (패스키 유지)")
    public ResponseEntity<Void> reset(
            @Valid @RequestBody PasswordRequests.Password input,
            HttpServletRequest request,
            HttpServletResponse response) {
        service.reset(
                MemberFlowCookies.read(request, secure),
                input.verificationId(),
                input.password(),
                request.getRemoteAddr());
        MemberFlowCookies.write(response, secure, "", Duration.ZERO);
        tokens.clear(response);
        tokens.clearCsrf(request, response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private ResponseEntity<TokenResponse> signedIn(
            IssuedTokens issued, HttpServletRequest request, HttpServletResponse response) {
        tokens.write(issued, response);
        tokens.clearCsrf(request, response);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(TokenResponse.from(issued));
    }
}
