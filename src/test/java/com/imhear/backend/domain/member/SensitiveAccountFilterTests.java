package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.member.controller.*;
import com.imhear.backend.domain.member.domain.MemberIdentity;
import com.imhear.backend.domain.member.service.EmailPasswordService;
import com.imhear.backend.global.config.SecurityProblemWriter;
import com.imhear.backend.global.error.BusinessException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class SensitiveAccountFilterTests {
    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void disabledMembershipFailsClosedWithANonNullSafeFailure() throws Exception {
        ObjectProvider<EmailPasswordService> provider = mock(ObjectProvider.class);
        var writer = mock(SecurityProblemWriter.class);
        var request = new MockHttpServletRequest("GET", "/api/v1/accounts/private");
        var response = new MockHttpServletResponse();
        SecurityContextHolder.getContext()
                .setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                        new MemberIdentity("10000000-0000-4000-8000-000000000001"), null, List.of()));
        var continued = new AtomicBoolean();
        new SensitiveAccountFilter(provider, writer).doFilter(request, response, (a, b) -> continued.set(true));
        assertThat(continued).isFalse();
        verify(writer)
                .write(
                        eq(MemberApiError.AUTH_NOT_ENABLED),
                        isA(BusinessException.class),
                        same(request),
                        same(response));
    }

    @Test
    @SuppressWarnings("unchecked")
    void anonymousRequestsContinueToTheExistingAuthenticationEntryPoint() throws Exception {
        ObjectProvider<EmailPasswordService> provider = mock(ObjectProvider.class);
        var writer = mock(SecurityProblemWriter.class);
        var continued = new AtomicBoolean();
        new SensitiveAccountFilter(provider, writer)
                .doFilter(
                        new MockHttpServletRequest("GET", "/api/v1/accounts/private"),
                        new MockHttpServletResponse(),
                        (a, b) -> continued.set(true));
        assertThat(continued).isTrue();
        verifyNoInteractions(provider, writer);
    }
}
