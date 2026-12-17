package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class SecurityApiTests {
    @Autowired
    MockMvc mvc;

    @Test
    void anonymousPrivateRequestsReturnSafeProblemWithoutRedirect() throws Exception {
        var result = mvc.perform(get("/api/v1/members/me?token=private-value"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.retryable").value(false))
                .andReturn();
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain("private-value", "/members/me");
    }

    @Test
    void unsafeAnonymousRequestRequiresCsrf() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
    }

    @Test
    void csrfIsExplicitNoStoreAndPublicDataRemainsPublic() throws Exception {
        mvc.perform(get("/api/v1/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/v1/quotes/005930")).andExpect(status().isServiceUnavailable());
    }

    @Test
    void corsAllowsOnlyNamedFrontendOrigins() throws Exception {
        mvc.perform(options("/api/v1/auth/login")
                        .header("Origin", "https://attacker.invalid")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
        mvc.perform(options("/api/v1/auth/login")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void oversizedAndChunkedAuthenticationBodiesAreRejectedBeforeParsing() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType("application/json").content("x".repeat(16385)))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.code").value("AUTH_REQUEST_TOO_LARGE"));
    }

    @Test
    void disabledAuthenticationIsUnavailableRatherThanAnOpenEndpoint() throws Exception {
        mvc.perform(
                        post("/api/v1/auth/login")
                                .with(org.springframework.security.test.web.servlet.request
                                        .SecurityMockMvcRequestPostProcessors.csrf())
                                .contentType("application/json")
                                .content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AUTH_NOT_ENABLED"));
    }

    @Autowired
    com.imhear.backend.global.config.SecurityProblemWriter writer;

    @Test
    void sessionStoreFailureUsesSafeProblemContractOutsideMvc() throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/v1/members/me");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        new com.imhear.backend.global.config.SessionFailureFilter(writer)
                .doFilter(request, response, (input, output) -> {
                    throw new org.springframework.data.redis.RedisConnectionFailureException("private-redis-secret");
                });
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getContentAsString())
                .contains("AUTH_SERVICE_UNAVAILABLE")
                .doesNotContain("private-redis-secret");
    }
}
