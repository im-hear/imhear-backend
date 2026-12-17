package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.dto.TokenResponse;
import com.imhear.backend.domain.member.service.*;
import com.imhear.backend.global.error.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@SecurityRequirement(name = "csrf")
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class TokenController {
    private final MemberTokenService tokens;
    private final AuthenticationService limits;
    private final MemberTokenCookies cookies;

    public TokenController(MemberTokenService tokens, AuthenticationService limits, MemberTokenCookies cookies) {
        this.tokens = tokens;
        this.limits = limits;
        this.cookies = cookies;
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh Token 일회 회전 및 Access Token 재발급")
    public ResponseEntity<TokenResponse> refresh(HttpServletRequest request, HttpServletResponse response) {
        limits.checkTokenRequest("refresh", request.getRemoteAddr());
        try {
            var issued = tokens.refresh(cookies.refresh(request));
            cookies.write(issued, response);
            cookies.clearCsrf(request, response);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(TokenResponse.from(issued));
        } catch (BusinessException error) {
            if (java.util.Set.of("REFRESH_TOKEN_INVALID", "REFRESH_TOKEN_REUSED", "MEMBER_NOT_ACTIVE")
                    .contains(error.code())) {
                cookies.clear(response);
                cookies.clearCsrf(request, response);
            }
            throw error;
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "현재 로그인 연결과 발급된 Access Token 폐기")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        limits.checkTokenRequest("logout", request.getRemoteAddr());
        try {
            tokens.logout(cookies.refresh(request));
        } catch (BusinessException error) {
            if (!error.code().equals("REFRESH_TOKEN_INVALID")) {
                throw error;
            }
        }
        cookies.clear(response);
        cookies.clearCsrf(request, response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/logout-all")
    @SecurityRequirement(name = "accessToken")
    @Operation(summary = "현재 회원의 모든 로그인 연결 폐기")
    public ResponseEntity<Void> logoutAll(
            @AuthenticationPrincipal MemberIdentity identity,
            HttpServletRequest request,
            HttpServletResponse response) {
        limits.checkTokenRequest("logout-all", request.getRemoteAddr());
        tokens.logoutAll(identity);
        cookies.clear(response);
        cookies.clearCsrf(request, response);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
