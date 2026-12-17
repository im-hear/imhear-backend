package com.imhear.backend.global.config;

import com.imhear.backend.domain.member.controller.MemberApiError;
import com.imhear.backend.global.error.ApiErrorCode;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.RedisSystemException;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 40)
public final class SessionFailureFilter extends OncePerRequestFilter {
    private final SecurityProblemWriter errors;

    public SessionFailureFilter(SecurityProblemWriter errors) {
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            chain.doFilter(request, response);
        } catch (RedisConnectionFailureException | QueryTimeoutException error) {
            errors.write(MemberApiError.AUTH_SERVICE_UNAVAILABLE, error, request, response);
        } catch (RedisSystemException | SerializationException error) {
            errors.write(ApiErrorCode.INTERNAL_ERROR, error, request, response);
        }
    }
}
