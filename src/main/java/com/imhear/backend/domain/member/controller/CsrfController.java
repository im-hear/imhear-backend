package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.service.AuthenticationService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.*;
import org.springframework.security.web.csrf.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class CsrfController {
    private final ObjectProvider<AuthenticationService> limits;

    public CsrfController(ObjectProvider<AuthenticationService> limits) {
        this.limits = limits;
    }

    @GetMapping("/csrf")
    @Operation(summary = "인증 쓰기 요청용 CSRF 토큰 발급")
    public ResponseEntity<CsrfResponse> csrf(CsrfToken token, HttpServletRequest request) {
        limits.ifAvailable(value -> value.checkCsrfRequest(request.getRemoteAddr()));
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(token.getHeaderName(), token.getToken()));
    }

    public record CsrfResponse(String headerName, String token) {
        @Override
        public String toString() {
            return "CsrfResponse[redacted]";
        }
    }
}
