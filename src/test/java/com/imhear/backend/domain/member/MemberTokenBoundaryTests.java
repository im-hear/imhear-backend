package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.member.controller.MemberTokenCookies;
import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.domain.member.service.*;
import java.time.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfTokenRepository;

class MemberTokenBoundaryTests {
    private final TokenTtlPolicy policy =
            new TokenTtlPolicy(Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(8), 10);

    private RefreshHandle handle() {
        return new RefreshHandle(
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), VerificationTokens.create());
    }

    @Test
    void revokeFailureCannotBeMistakenForSuccessfulLogout() {
        var grants = mock(RedisTokenGrantStore.class);
        var failure = new IllegalArgumentException("private-store-error");
        doThrow(failure).when(grants).revoke(any(), anyString());
        var service = new MemberTokenService(grants, mock(AccessTokenIssuer.class), mock(MemberService.class), policy);
        assertThatThrownBy(() -> service.logout(handle().value())).isSameAs(failure);
    }

    @Test
    void malformedLogoutProofCannotRevokeARealSession() {
        var grants = mock(RedisTokenGrantStore.class);
        var service = new MemberTokenService(grants, mock(AccessTokenIssuer.class), mock(MemberService.class), policy);
        service.logout("invalid");
        verifyNoInteractions(grants);
    }

    @Test
    void productionRefreshCookieUsesHostPrefixAndSecureFlags() {
        Instant now = Instant.parse("2026-12-17T00:00:00Z");
        var cookie = new MemberTokenCookies(true, Clock.fixed(now, ZoneOffset.UTC), mock(CsrfTokenRepository.class));
        var refresh = handle();
        var grant = new TokenGrant(
                refresh.memberId(), refresh.sessionId(), now, now.plusSeconds(1800), now.plusSeconds(28800));
        var issued = new IssuedTokens(
                new AccessJwt("ephemeral-test-token", now, now.plusSeconds(300)),
                refresh,
                grant,
                new MemberProfile(refresh.memberId(), "fixture@example.test", "테스트", false));
        var response = new MockHttpServletResponse();
        cookie.write(issued, response);
        assertThat(response.getHeader("Set-Cookie"))
                .startsWith("__Host-IMHEAR_REFRESH=")
                .contains("HttpOnly", "Secure", "SameSite=Strict", "Path=/", "Max-Age=1800")
                .doesNotContain("Domain=");
        cookie.clear(response);
        assertThat(response.getHeaders("Set-Cookie"))
                .anySatisfy(value -> assertThat(value).contains("Max-Age=0"));
    }
}
