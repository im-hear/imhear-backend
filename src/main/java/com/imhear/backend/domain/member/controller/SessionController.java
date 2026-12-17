package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.service.AuthenticationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class SessionController {
    private final CsrfTokenRepository tokens;
    private final ObjectProvider<AuthenticationService> limits;

    public SessionController(CsrfTokenRepository tokens, ObjectProvider<AuthenticationService> limits) {
        this.limits = limits;
        this.tokens = tokens;
    }

    @GetMapping("/csrf")
    @Operation(summary = "상태 변경 요청용 CSRF 토큰 발급")
    public ResponseEntity<CsrfResponse> csrf(CsrfToken token, HttpServletRequest request) {
        limits.ifAvailable(value -> value.checkCsrfRequest(request.getRemoteAddr()));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(token.getHeaderName(), token.getToken()));
    }

    @SecurityRequirement(name = "csrf")
    @PostMapping("/logout")
    @Operation(summary = "현재 세션 로그아웃")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        tokens.saveToken(null, request, response);
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    public record CsrfResponse(String headerName, String token) {
        @Override
        public String toString() {
            return "CsrfResponse[redacted]";
        }
    }
}
