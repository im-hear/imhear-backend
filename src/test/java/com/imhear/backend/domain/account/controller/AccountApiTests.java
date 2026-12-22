package com.imhear.backend.domain.account.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.account.dto.*;
import com.imhear.backend.domain.account.exception.AccountError;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.member.dto.PasswordRequests;
import com.imhear.backend.domain.member.service.EmailPasswordService;
import com.imhear.backend.domain.member.service.MemberTokenService;
import com.imhear.backend.global.error.BusinessException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class AccountApiTests {
    private static final String ROOT = "/api/v1/accounts";
    private static final String MEMBER = "active-member";
    private static final String AUTH = "Bearer test-token";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    JwtDecoder decoder;

    @MockitoBean
    MemberTokenService tokens;

    @MockitoBean
    EmailPasswordService members;

    @MockitoBean
    AccountService accounts;

    private void login(boolean passkey) {
        when(decoder.decode("test-token"))
                .thenReturn(Jwt.withTokenValue("test-token")
                        .header("alg", "RS256")
                        .subject(MEMBER)
                        .claim("sid", "session")
                        .build());
        when(members.security(MEMBER)).thenReturn(new PasswordRequests.SecurityState(true, passkey));
    }

    @ParameterizedTest
    @ValueSource(strings = {ROOT, ROOT + "/paper/orders"})
    void anonymousCannotReadAccounts(String path) throws Exception {
        mvc.perform(get(path))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        verifyNoInteractions(accounts);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {ROOT, ROOT + "/paper/balance", ROOT + "/paper/holdings", ROOT + "/paper/orders", "/api/v1/orders"
            })
    void registeredPasskeyIsRequired(String path) throws Exception {
        login(false);
        mvc.perform(get(path).header("Authorization", AUTH))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSKEY_REQUIRED"));
        verify(tokens).assertAccess(MEMBER, "session");
        verifyNoInteractions(accounts);
    }

    @Test
    void accountPathMatchesWithDeploymentContext() throws Exception {
        login(false);
        mvc.perform(get("/app" + ROOT).contextPath("/app").header("Authorization", AUTH))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSKEY_REQUIRED"));
        verifyNoInteractions(accounts);
    }

    @Test
    void registrationAloneNeverAuthorizesWrites() throws Exception {
        login(true);
        mvc.perform(post(ROOT).header("Authorization", AUTH).with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSKEY_REAUTHENTICATION_REQUIRED"));
        verifyNoInteractions(accounts);
    }

    @Test
    void bearerSubjectOwnsTheRequestAndResponsesDoNotExposeIdentity() throws Exception {
        login(true);
        var summary = new AccountSummary("paper", "paper", "kiwoom-rest", "KRW");
        var at = Instant.parse("2026-01-01T00:00:00Z");
        when(accounts.accounts(MEMBER)).thenReturn(List.of(summary));
        when(accounts.balance(MEMBER, "paper")).thenReturn(new AccountBalance(summary, at, new Balance("123", "456")));
        when(accounts.holdings(MEMBER, "paper")).thenReturn(new AccountHoldings(summary, at, List.of()));

        var result = mvc.perform(get(ROOT).param("memberId", "another-member").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$[0].accountId").value("paper"))
                .andExpect(jsonPath("$[0].memberId").doesNotExist())
                .andExpect(jsonPath("$[0].accountNumber").doesNotExist())
                .andReturn();
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain(MEMBER, "test-token", "appKey", "secretKey");
        mvc.perform(get(ROOT + "/paper/balance").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.balance.cashBalance").value("123"))
                .andExpect(jsonPath("$.balance.totalEvaluation").value("456"));
        mvc.perform(get(ROOT + "/paper/holdings").header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.holdings").isArray())
                .andExpect(jsonPath("$.holdings").isEmpty());
    }

    @Test
    void orderHistoryUsesOnlyBearerIdentityAndReturnsPrivateDailyRows() throws Exception {
        login(true);
        var order = new PaperOrderRow("0000123", "005930", "BUY", 5, 70000, 2, 3);
        when(accounts.orders(MEMBER, "paper"))
                .thenReturn(new PaperOrderHistory("paper", LocalDate.of(2026, 12, 1), List.of(order)));
        mvc.perform(get(ROOT + "/paper/orders")
                        .param("memberId", "another-member")
                        .param("date", "1990-01-01")
                        .header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accountId").value("paper"))
                .andExpect(jsonPath("$.date").value("2026-12-01"))
                .andExpect(jsonPath("$.orders[0].orderNumber").value("0000123"))
                .andExpect(jsonPath("$.orders[0].symbol").value("005930"))
                .andExpect(jsonPath("$.orders[0].side").value("BUY"))
                .andExpect(jsonPath("$.orders[0].quantity").value(5))
                .andExpect(jsonPath("$.orders[0].price").value(70000))
                .andExpect(jsonPath("$.orders[0].filledQuantity").value(2))
                .andExpect(jsonPath("$.orders[0].status").value("PARTIAL"))
                .andExpect(jsonPath("$.orders[0].remainingQuantity").value(3))
                .andExpect(jsonPath("$.memberId").doesNotExist())
                .andExpect(jsonPath("$.accountNumber").doesNotExist());
        verify(accounts).orders(MEMBER, "paper");
    }

    @ParameterizedTest
    @CsvSource({
        "NOT_FOUND,404,false",
        "DISABLED,503,false",
        "PROVIDER_UNAVAILABLE,503,true",
        "INVALID_RESPONSE,502,false",
        "ACCOUNT_MISMATCH,502,false"
    })
    void safeAccountFailures(AccountError error, int expected, boolean retryable) throws Exception {
        login(true);
        when(accounts.balance(MEMBER, "other"))
                .thenThrow(new BusinessException(error, new IllegalStateException("private-provider-response")));
        var result = mvc.perform(get(ROOT + "/other/balance")
                        .param("memberId", "another-member")
                        .header("Authorization", AUTH))
                .andExpect(status().is(expected))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.code").value(error.code()))
                .andExpect(jsonPath("$.retryable").value(retryable))
                .andReturn();
        assertThat(result.getResponse().getContentAsString())
                .doesNotContain("private-provider-response", "another-member", "test-token");
        when(accounts.orders(MEMBER, "other")).thenThrow(new BusinessException(error));
        mvc.perform(get(ROOT + "/other/orders").header("Authorization", AUTH))
                .andExpect(status().is(expected))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value(error.code()))
                .andExpect(jsonPath("$.retryable").value(retryable));
    }

    @Test
    void openApiIncludesReadOnlyBearerOperations() throws Exception {
        var docs = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        for (var path : List.of(
                ROOT, ROOT + "/{accountId}/balance", ROOT + "/{accountId}/holdings", ROOT + "/{accountId}/orders")) {
            docs.andExpect(jsonPath("paths['" + path + "'].get.security[0].accessToken")
                            .isArray())
                    .andExpect(jsonPath("paths['" + path + "'].get.responses['200'].content")
                            .exists())
                    .andExpect(jsonPath("paths['" + path + "'].get.responses['403']")
                            .exists())
                    .andExpect(jsonPath("paths['" + path + "'].post").doesNotExist());
        }
    }
}
