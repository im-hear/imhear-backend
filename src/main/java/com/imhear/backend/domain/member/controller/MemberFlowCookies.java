package com.imhear.backend.domain.member.controller;

import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import jakarta.servlet.http.*;
import java.time.Duration;
import org.springframework.http.*;

/** 이메일 소유 확인 권한은 로그인 쿠키와 분리한다. */
final class MemberFlowCookies {
    private MemberFlowCookies() {}

    static String read(HttpServletRequest request, boolean secure) {
        String found = null;
        if (request.getCookies() != null)
            for (var cookie : request.getCookies())
                if (cookie.getName().equals(name(secure))) {
                    if (found != null) throw invalid();
                    found = cookie.getValue();
                }
        if (found == null || !found.matches("[A-Za-z0-9_-]{43}")) throw invalid();
        return found;
    }

    static void write(HttpServletResponse response, boolean secure, String value, Duration ttl) {
        response.addHeader(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(name(secure), value)
                        .httpOnly(true)
                        .secure(secure)
                        .sameSite("Strict")
                        .path("/")
                        .maxAge(ttl)
                        .build()
                        .toString());
    }

    private static String name(boolean secure) {
        return secure ? "__Host-IMHEAR_FLOW" : "IMHEAR_FLOW";
    }

    private static BusinessException invalid() {
        return new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
    }
}
