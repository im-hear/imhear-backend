package com.imhear.backend.domain.order.controller;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.imhear.backend.domain.member.dto.PasswordRequests;
import com.imhear.backend.domain.member.service.EmailPasswordService;
import com.imhear.backend.domain.member.service.MemberTokenService;
import com.imhear.backend.domain.order.dto.*;
import com.imhear.backend.domain.order.service.OrderService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest
@AutoConfigureMockMvc
class OrderDraftApiTests {
    private static final String ACCOUNT = "00000000-0000-4000-8000-000000000001";
    private static final String KEY = "00000000-0000-4000-8000-000000000002";
    private static final String DRAFT = "00000000-0000-4000-8000-000000000003";
    private static final String ROOT = "/api/v1/accounts/" + ACCOUNT;
    private static final String DRAFTS = ROOT + "/order-drafts";
    private static final String AUTH = "Bearer test-token";
    private static final String BODY =
            """
            {"symbol":"000001","side":"BUY","orderType":"LIMIT","limitPrice":"10000","quantity":"2"}""";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    JwtDecoder decoder;

    @MockitoBean
    MemberTokenService tokens;

    @MockitoBean
    EmailPasswordService members;

    @MockitoBean
    OrderService orders;

    @MockitoBean
    com.imhear.backend.domain.order.service.PaperOrderService paper;

    @Test
    void executionRequiresPasskeyCsrfAndStrictInput() throws Exception {
        String path = DRAFTS + "/" + DRAFT;
        String proof = "{\"ceremonyId\":\"" + "A".repeat(43) + "\",\"credential\":{}}";
        login(false);
        mvc.perform(post(path + "/approval/options")
                        .header("Authorization", AUTH)
                        .with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post(path + "/execute")
                        .header("Authorization", AUTH)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(proof))
                .andExpect(status().isForbidden());
        login(true);
        mvc.perform(post(path + "/execute")
                        .header("Authorization", AUTH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(proof))
                .andExpect(status().isForbidden());
        mvc.perform(post(path + "/execute")
                        .header("Authorization", AUTH)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":\"100\"," + proof.substring(1)))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path + "/execute")
                        .header("Authorization", AUTH)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("x".repeat(16385)))
                .andExpect(status().is(413));
        verifyNoInteractions(paper);
        when(paper.execute(
                        eq(new com.imhear.backend.domain.member.domain.MemberIdentity("owner", "session")),
                        eq(ACCOUNT),
                        eq(DRAFT),
                        eq("A".repeat(43)),
                        any()))
                .thenReturn(new Execution(DRAFT, "UNKNOWN", null, Instant.EPOCH));
        mvc.perform(post(path + "/execute")
                        .header("Authorization", AUTH)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(proof))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("UNKNOWN"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    private void login(boolean passkey) {
        when(decoder.decode("test-token"))
                .thenReturn(Jwt.withTokenValue("test-token")
                        .header("alg", "RS256")
                        .subject("owner")
                        .claim("sid", "session")
                        .build());
        when(members.security("owner")).thenReturn(new PasswordRequests.SecurityState(true, passkey));
    }

    private static MockHttpServletRequestBuilder draft(String body) {
        return post(DRAFTS)
                .header("Authorization", AUTH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    @Test
    void allRoutesRequireLoginAndPasskey() throws Exception {
        mvc.perform(post(DRAFTS).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT + "/order-capacity")).andExpect(status().isUnauthorized());
        mvc.perform(get(DRAFTS + "/" + DRAFT)).andExpect(status().isUnauthorized());
        login(false);
        mvc.perform(draft(BODY).with(csrf()).header("Idempotency-Key", KEY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSKEY_REQUIRED"));
        mvc.perform(get(ROOT + "/order-capacity").header("Authorization", AUTH)).andExpect(status().isForbidden());
        mvc.perform(get(DRAFTS + "/" + DRAFT).header("Authorization", AUTH)).andExpect(status().isForbidden());
        verifyNoInteractions(orders);
    }

    @Test
    void creatingDraftStillRequiresCsrfAndIdempotencyKey() throws Exception {
        login(true);
        mvc.perform(draft(BODY).header("Idempotency-Key", KEY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
        mvc.perform(draft(BODY).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(draft(BODY).with(csrf()).header("Idempotency-Key", "invalid"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(orders);
    }

    @Test
    void otherWritesRemainBlocked() throws Exception {
        login(true);
        for (var write : java.util.List.of(
                put(DRAFTS),
                delete(DRAFTS),
                post(DRAFTS + "/" + DRAFT + "/approve"),
                post(DRAFTS + "/"),
                post(ROOT + "/orders"),
                post("/api/v1/orders"))) {
            mvc.perform(write.with(csrf()).header("Authorization", AUTH))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("PASSKEY_REAUTHENTICATION_REQUIRED"));
        }
        verifyNoInteractions(orders);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"quantity\":2",
                "\"quantity\":\"2\",\"quantity\":\"3\"",
                "\"quantity\":\"2\",\"memberId\":\"other\"",
                "\"quantity\":\"2\",\"approved\":true",
                "\"quantity\":\"\"",
                "\"quantity\":null"
            })
    void refusesCoercionDuplicateKeysAndExtraFields(String fields) throws Exception {
        login(true);
        mvc.perform(draft(BODY.replace("\"quantity\":\"2\"", fields))
                        .with(csrf())
                        .header("Idempotency-Key", KEY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"));
        verifyNoInteractions(orders);
    }

    @Test
    void usesOnlyAuthenticatedIdentityAndReturnsUncachedSnapshots() throws Exception {
        login(true);
        var at = Instant.parse("2026-01-01T00:00:00Z");
        var terms = new OrderTerms("000001", "BUY", "LIMIT", "10000");
        var capacity = new OrderCapacity(ACCOUNT, "000001", "BUY", "LIMIT", "10000", "10000", "30000", "3", at);
        var saved = new OrderDraft(
                DRAFT, ACCOUNT, "000001", "BUY", "LIMIT", "10000", "2", "10000", "20000", at, at.plusSeconds(60));
        when(orders.capacity("owner", ACCOUNT, terms)).thenReturn(capacity);
        when(orders.create("owner", ACCOUNT, KEY, terms, "2")).thenReturn(saved);
        when(orders.get("owner", ACCOUNT, DRAFT)).thenReturn(saved);
        mvc.perform(get(ROOT + "/order-capacity")
                        .header("Authorization", AUTH)
                        .param("symbol", "000001")
                        .param("side", "BUY")
                        .param("orderType", "LIMIT")
                        .param("limitPrice", "10000")
                        .param("memberId", "other"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.availableQuantity").value("3"))
                .andExpect(jsonPath("$.availableAmount").value("30000"));
        mvc.perform(draft(BODY).with(csrf()).header("Idempotency-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.draftId").value(DRAFT))
                .andExpect(jsonPath("$.memberId").doesNotExist());
        mvc.perform(get(DRAFTS + "/" + DRAFT).header("Authorization", AUTH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.estimatedAmount").value("20000"));
    }

    @Test
    void marketOrderOmitsLimitPrice() throws Exception {
        login(true);
        var terms = new OrderTerms("000001", "SELL", "MARKET", null);
        mvc.perform(draft(
                                """
                        {"symbol":"000001","side":"SELL","orderType":"MARKET","quantity":"1"}""")
                        .with(csrf())
                        .header("Idempotency-Key", KEY))
                .andExpect(status().isOk());
        verify(orders).create("owner", ACCOUNT, KEY, terms, "1");
    }

    @Test
    void schemaDocumentsOnlyDraftAndCapacityEndpoints() throws Exception {
        var base = "/api/v1/accounts/{accountId}";
        mvc.perform(get("/v3/api-docs"))
                .andExpect(jsonPath("paths['" + base + "/order-drafts/{draftId}/execute'].post")
                        .exists())
                .andExpect(jsonPath("paths['" + base + "/order-drafts/{draftId}/approval/options'].post")
                        .exists())
                .andExpect(jsonPath("paths['" + base + "/order-drafts/{draftId}/execution'].get")
                        .exists())
                .andExpect(status().isOk())
                .andExpect(jsonPath("paths['" + base + "/order-capacity'].get.security[0].accessToken")
                        .isArray())
                .andExpect(jsonPath("paths['" + base + "/order-drafts'].post.security[0].accessToken")
                        .isArray())
                .andExpect(jsonPath("paths['" + base + "/order-drafts'].post.requestBody")
                        .exists())
                .andExpect(jsonPath("paths['" + base + "/order-drafts/{draftId}'].get.responses['410']")
                        .exists())
                .andExpect(jsonPath("paths['" + base + "/order-drafts/{draftId}'].post")
                        .doesNotExist());
    }
}
