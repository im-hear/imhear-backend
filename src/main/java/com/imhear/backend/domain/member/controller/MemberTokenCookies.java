package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.dto.IssuedTokens;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import jakarta.servlet.http.*;
import java.time.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

@Component
public class MemberTokenCookies {
    private final boolean secure;
    private final Clock clock;
    private final CsrfTokenRepository csrf;

    public MemberTokenCookies(
            @Value("${member.cookie-secure:true}") boolean secure, Clock clock, CsrfTokenRepository csrf) {
        this.secure = secure;
        this.clock = clock;
        this.csrf = csrf;
    }

    public static String refreshName(boolean secure) {
        return secure ? "__Host-IMHEAR_REFRESH" : "IMHEAR_REFRESH";
    }

    public static String csrfName(boolean secure) {
        return secure ? "__Host-IMHEAR_CSRF" : "IMHEAR_CSRF";
    }

    public String browserProof(HttpServletRequest request) {
        var token = csrf.loadToken(request);
        if (token == null || token.getToken() == null || token.getToken().length() > 256) {
            throw new BusinessException(MemberError.CSRF_REJECTED);
        }
        return token.getToken();
    }

    public String refresh(HttpServletRequest request) {
        String found = null;
        if (request.getCookies() == null) {
            return null;
        }
        for (var cookie : request.getCookies()) {
            if (cookie.getName().equals(refreshName(secure))) {
                if (found != null
                        || cookie.getValue() == null
                        || cookie.getValue().length() > 128) {
                    throw new BusinessException(MemberError.REFRESH_TOKEN_INVALID);
                }
                found = cookie.getValue();
            }
        }
        return found;
    }

    public void write(IssuedTokens tokens, HttpServletResponse response) {
        Duration maxAge = Duration.between(clock.instant(), tokens.grant().refreshExpiresAt());
        response.addHeader(
                HttpHeaders.SET_COOKIE, cookie(tokens.refresh().value(), maxAge.isNegative() ? Duration.ZERO : maxAge));
    }

    public void clear(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO));
    }

    public void clearCsrf(HttpServletRequest request, HttpServletResponse response) {
        csrf.saveToken(null, request, response);
    }

    private String cookie(String value, Duration age) {
        return ResponseCookie.from(refreshName(secure), value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Strict")
                .path("/")
                .maxAge(age)
                .build()
                .toString();
    }
}
