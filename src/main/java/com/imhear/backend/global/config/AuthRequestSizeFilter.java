package com.imhear.backend.global.config;

import com.imhear.backend.domain.member.controller.MemberApiError;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** JSON 인증 요청은 Content-Length 유무와 관계없이 읽기 전에 크기를 제한한다. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public final class AuthRequestSizeFilter extends OncePerRequestFilter {
    private static final int MAX_BYTES = 16384;
    private final SecurityProblemWriter errors;

    public AuthRequestSizeFilter(SecurityProblemWriter errors) {
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !(path.startsWith("/api/v1/auth/")
                        || path.startsWith("/api/v1/accounts/")
                        || path.startsWith("/api/v1/agent/")
                        || path.startsWith("/api/v1/members/security/"))
                || !"POST".equals(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (body.length > MAX_BYTES) {
            errors.write(
                    MemberApiError.AUTH_REQUEST_TOO_LARGE,
                    new IllegalArgumentException("Request body too large"),
                    request,
                    response);
            return;
        }
        var input = new ByteArrayInputStream(body);
        chain.doFilter(
                new HttpServletRequestWrapper(request) {
                    @Override
                    public ServletInputStream getInputStream() {
                        return new ServletInputStream() {
                            @Override
                            public int read() {
                                return input.read();
                            }

                            @Override
                            public int read(byte[] target, int offset, int length) {
                                return input.read(target, offset, length);
                            }

                            @Override
                            public boolean isFinished() {
                                return input.available() == 0;
                            }

                            @Override
                            public boolean isReady() {
                                return true;
                            }

                            @Override
                            public void setReadListener(ReadListener listener) {
                                throw new UnsupportedOperationException("Authentication bodies are synchronous");
                            }
                        };
                    }

                    @Override
                    public BufferedReader getReader() {
                        return new BufferedReader(
                                new InputStreamReader(getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
                    }
                },
                response);
    }
}
