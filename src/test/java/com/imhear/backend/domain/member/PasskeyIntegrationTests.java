package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.imhear.backend.domain.account.dto.PaperOrderHistory;
import com.imhear.backend.domain.account.dto.PaperOrderRow;
import com.imhear.backend.domain.account.dto.PaperReceipt;
import com.imhear.backend.domain.account.dto.TradingLimits;
import com.imhear.backend.domain.account.service.AccountService;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.domain.member.service.OrderPasskeyService;
import com.imhear.backend.global.error.BusinessException;
import fixtures.auth.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.*;

@EnabledIfEnvironmentVariable(named = "MEMBER_INTEGRATION", matches = "true")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "member.enabled=true",
            "order.paper-enabled=true",
            "member.password-enabled=false",
            "member.passkeys.enabled=true",
            "member.cookie-secure=false",
            "member.mail-starttls=false"
        })
class PasskeyIntegrationTests {
    private static final String RUN = "imhear:test:passkeys:" + UUID.randomUUID();
    private static final String ORIGIN = "http://localhost:5173";

    @Value("${local.server.port}")
    int port;

    @Autowired
    ObjectMapper json;

    @Autowired
    OrderPasskeyService orders;

    @MockitoBean
    AccountService accounts;

    @Autowired
    MemberRepository members;

    @Autowired
    RecoveryCodeRepository codes;

    @Autowired
    org.springframework.data.redis.connection.RedisConnectionFactory redisFactory;

    private HttpClient client;
    private String access;
    private String verificationId;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        var key = TestJwtKeys.settings();
        r.add("member.tokens.issuer", key::issuer);
        r.add("member.tokens.audience", key::audience);
        r.add("member.tokens.key-id", key::keyId);
        r.add("member.tokens.private-key-file", key::privateKeyFile);
        r.add("member.tokens.public-jwks-file", key::publicJwksFile);
        r.add("member.tokens.namespace", () -> RUN + ":tokens");
        r.add("member.passkeys.namespace", () -> RUN);
        r.add("member.rate-limit-namespace", () -> RUN + ":limits");
        r.add("member.db-url", () -> "jdbc:mysql://127.0.0.1:13316/imhear_member_test");
        r.add("member.redis-database", () -> 14);
        r.add("member.mail-host", () -> "127.0.0.1");
        r.add("member.mail-port", () -> 11035);
        r.add("member.mail-username", () -> "");
        r.add("member.mail-password", () -> "");
    }

    @BeforeEach
    void browser() {
        client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .build();
        access = null;
        verificationId = "A".repeat(43);
        var redis = new StringRedisTemplate(redisFactory);
        try (var scan = redis.scan(org.springframework.data.redis.core.ScanOptions.scanOptions()
                .match(RUN + ":limits:*")
                .count(100)
                .build())) {
            var keys = new ArrayList<String>();
            scan.forEachRemaining(keys::add);
            if (!keys.isEmpty()) redis.delete(keys);
        }
    }

    @Test
    void paperOrderWithSignedApprovalSubmitsOnceAndReadsStoredResult() throws Exception {
        var device = new PasskeyDevice();
        String member = signup(email(), device)
                .path("authentication")
                .path("member")
                .path("id")
                .asText();
        String account = UUID.randomUUID().toString();
        when(accounts.tradingLimits(member, account, "005930", true, "70000"))
                .thenReturn(new TradingLimits("70000", "700000", "10"));
        when(accounts.submitPaper(eq(member), eq(account), eq("005930"), eq(true), eq("70000"), eq("2"), any()))
                .thenReturn(new PaperReceipt("ACCEPTED", "0000123"));
        String base = paperDraft(account);
        var proof = paperProof(base, device, member, 1);
        String key = UUID.randomUUID().toString();
        assertThat(post(base + "/execute", proof).statusCode()).isEqualTo(400);
        assertThat(post(base + "/execute", proof, "invalid").statusCode()).isEqualTo(400);
        var accepted = post(base + "/execute", proof, key);
        assertThat(accepted.statusCode()).isEqualTo(200);
        assertThat(body(accepted).path("status").asText()).isEqualTo("ACCEPTED");
        assertThat(body(post(base + "/execute", proof, key))).isEqualTo(body(accepted));
        assertThat(body(get(base + "/execution", access))).isEqualTo(body(accepted));
        String another = paperDraft(account);
        var conflict = post(another + "/execute", paperProof(another, device, member, 2), key);
        assertThat(conflict.statusCode()).isEqualTo(409);
        assertThat(body(conflict).path("code").asText()).isEqualTo("ORDER_IDEMPOTENCY_CONFLICT");
        assertThat(get(another + "/execution", access).statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/accounts/" + account + "/pending-execution", access)
                        .statusCode())
                .isEqualTo(204);
        verify(accounts).submitPaper(eq(member), eq(account), eq("005930"), eq(true), eq("70000"), eq("2"), any());
    }

    @Test
    void hundredConcurrentExecutionsWithSameKeyDispatchOnce() throws Exception {
        concurrentExecutions(false);
    }

    @Test
    void hundredConcurrentExecutionsWithDistinctKeysForOneDraftDispatchOnce() throws Exception {
        concurrentExecutions(true);
    }

    private void concurrentExecutions(boolean distinctKeys) throws Exception {
        var device = new PasskeyDevice();
        String member = signup(email(), device).at("/authentication/member/id").asText();
        var options = body(post("/api/v1/auth/passkeys/login/options", Map.of()));
        var signed = post(
                "/api/v1/auth/passkeys/login",
                finish(
                        options,
                        device.assertion(options.at("/publicKey/challenge").asText(), ORIGIN, member, 1, true)));
        assertThat(signed.statusCode()).isEqualTo(200);
        access = body(signed).path("accessToken").asText();
        String account = UUID.randomUUID().toString();
        when(accounts.tradingLimits(member, account, "005930", true, "70000"))
                .thenReturn(new TradingLimits("70000", "700000", "10"));
        var dispatches = new AtomicInteger();
        when(accounts.submitPaper(eq(member), eq(account), eq("005930"), eq(true), eq("70000"), eq("2"), any()))
                .thenAnswer(call -> {
                    dispatches.incrementAndGet();
                    return new PaperReceipt("ACCEPTED", "0000123");
                });
        String base = paperDraft(account);
        var proof = paperProof(base, device, member, 2);
        String csrf = body(get("/api/v1/auth/csrf", null)).path("token").asText();
        String sharedKey = UUID.randomUUID().toString();
        int count = 100;
        var start = new CyclicBarrier(count);
        var responses = new ArrayList<HttpResponse<String>>(count);
        var statuses = new TreeMap<Integer, Integer>();
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var requests = new ArrayList<Future<HttpResponse<String>>>(count);
            for (int i = 0; i < count; i++) {
                String key = distinctKeys ? UUID.randomUUID().toString() : sharedKey;
                var request = postRequest(base + "/execute", proof, key, csrf);
                requests.add(workers.submit(() -> {
                    start.await(15, TimeUnit.SECONDS);
                    return client.send(request, HttpResponse.BodyHandlers.ofString());
                }));
            }
            for (var pending : requests) {
                var response = pending.get(50, TimeUnit.SECONDS);
                responses.add(response);
                statuses.merge(response.statusCode(), 1, Integer::sum);
            }
        }
        System.out.printf(
                "paper order concurrent requests=%d keys=%d http=%s dispatches=%d%n",
                count, distinctKeys ? count : 1, statuses, dispatches.get());
        assertThat(statuses.keySet()).contains(200).isSubsetOf(200, 202);
        verify(accounts).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
        var result = get(base + "/execution", access);
        assertThat(result.statusCode()).isEqualTo(200);
        var stored = body(result);
        assertThat(stored.path("status").asText()).isEqualTo("ACCEPTED");
        assertThat(stored.path("orderNumber").asText()).isEqualTo("0000123");
        assertThat(stored.path("draftId").asText()).isEqualTo(base.substring(base.lastIndexOf('/') + 1));
        for (var response : responses) {
            var record = body(response);
            if (response.statusCode() == 200) {
                assertThat(record).isEqualTo(stored);
            } else {
                assertThat(record.path("draftId")).isEqualTo(stored.path("draftId"));
                assertThat(record.path("status").asText()).isEqualTo("SUBMITTING");
            }
        }
    }

    @Test
    void replayWhileBrokerIsPendingReadsCommittedClaimThenFinalReceipt() throws Exception {
        var device = new PasskeyDevice();
        String member = signup(email(), device).at("/authentication/member/id").asText();
        String account = UUID.randomUUID().toString();
        when(accounts.tradingLimits(member, account, "005930", true, "70000"))
                .thenReturn(new TradingLimits("70000", "700000", "10"));
        var dispatched = new CountDownLatch(1);
        var respond = new CountDownLatch(1);
        when(accounts.submitPaper(eq(member), eq(account), eq("005930"), eq(true), eq("70000"), eq("2"), any()))
                .thenAnswer(call -> {
                    dispatched.countDown();
                    if (!respond.await(8, TimeUnit.SECONDS)) throw new AssertionError("Broker response not released");
                    return new PaperReceipt("ACCEPTED", "0000123");
                });
        String base = paperDraft(account);
        var proof = paperProof(base, device, member, 1);
        String key = UUID.randomUUID().toString();
        try (var worker = Executors.newSingleThreadExecutor()) {
            var original = worker.submit(() -> post(base + "/execute", proof, key));
            try {
                assertThat(dispatched.await(5, TimeUnit.SECONDS)).isTrue();
                var pending = post(base + "/execute", proof, key);
                assertThat(pending.statusCode()).isEqualTo(202);
                assertThat(body(pending).path("status").asText()).isEqualTo("SUBMITTING");
                assertThat(body(get(base + "/execution", access))).isEqualTo(body(pending));
                assertThat(body(get("/api/v1/accounts/" + account + "/pending-execution", access)))
                        .isEqualTo(body(pending));
            } finally {
                respond.countDown();
            }
            var accepted = original.get(10, TimeUnit.SECONDS);
            assertThat(accepted.statusCode()).isEqualTo(200);
            assertThat(body(accepted).path("status").asText()).isEqualTo("ACCEPTED");
            assertThat(body(accepted).path("orderNumber").asText()).isEqualTo("0000123");
            assertThat(body(post(base + "/execute", proof, key))).isEqualTo(body(accepted));
            assertThat(body(get(base + "/execution", access))).isEqualTo(body(accepted));
            assertThat(get("/api/v1/accounts/" + account + "/pending-execution", access)
                            .statusCode())
                    .isEqualTo(204);
        }
        verify(accounts).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    @Test
    void lostBrokerResponseBlocksAnotherDraftAndNeverResends() throws Exception {
        var device = new PasskeyDevice();
        String member = signup(email(), device).at("/authentication/member/id").asText();
        String account = UUID.randomUUID().toString();
        when(accounts.tradingLimits(member, account, "005930", true, "70000"))
                .thenReturn(new TradingLimits("70000", "700000", "10"));
        when(accounts.submitPaper(eq(member), eq(account), eq("005930"), eq(true), eq("70000"), eq("2"), any()))
                .thenThrow(new java.io.UncheckedIOException(new SocketTimeoutException()));
        String base = paperDraft(account);
        var proof = paperProof(base, device, member, 1);
        String key = UUID.randomUUID().toString();
        var uncertain = post(base + "/execute", proof, key);
        assertThat(uncertain.statusCode()).isEqualTo(202);
        assertThat(body(uncertain).path("status").asText()).isEqualTo("UNKNOWN");
        // 빈 목록과 조건이 같은 체결 모두 불확실한 제출을 자동 확정할 근거가 아니다.
        var day = java.time.LocalDate.of(2026, 12, 21);
        var matching = new PaperOrderRow("0000123", "005930", "BUY", 2, 70000, 2, 0);
        when(accounts.orders(member, account))
                .thenReturn(new PaperOrderHistory(account, day, List.of()))
                .thenReturn(new PaperOrderHistory(account, day, List.of(matching)));
        String path = "/api/v1/accounts/" + account;
        assertThat(body(get(path + "/orders", access)).path("orders").size()).isZero();
        assertThat(body(get(path + "/orders", access)).at("/orders/0/status").asText())
                .isEqualTo("FILLED");
        assertThat(body(get(path + "/pending-execution", access))).isEqualTo(body(uncertain));
        var retry = post(base + "/execute", proof, key);
        assertThat(retry.statusCode()).isEqualTo(202);
        assertThat(body(retry)).isEqualTo(body(uncertain));
        String another = paperDraft(account);
        assertThat(another).isNotEqualTo(base);
        var blocked = post(
                another + "/execute",
                paperProof(another, device, member, 2),
                UUID.randomUUID().toString());
        assertThat(blocked.statusCode()).isEqualTo(409);
        assertThat(body(blocked).path("code").asText()).isEqualTo("ORDER_ACCOUNT_BUSY");
        assertThat(get(another + "/execution", access).statusCode()).isEqualTo(404);
        assertThat(body(get(base + "/execution", access))).isEqualTo(body(uncertain));
        verify(accounts).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    @Test
    void localRejectionReplaysSameProblemAndDoesNotRetryTheProvider() throws Exception {
        var device = new PasskeyDevice();
        String member = signup(email(), device).at("/authentication/member/id").asText();
        String account = UUID.randomUUID().toString();
        when(accounts.tradingLimits(member, account, "005930", true, "70000"))
                .thenReturn(new TradingLimits("70000", "700000", "10"));
        var reason = com.imhear.backend.domain.account.exception.AccountError.CAPACITY_EXCEEDED;
        when(accounts.submitPaper(eq(member), eq(account), eq("005930"), eq(true), eq("70000"), eq("2"), any()))
                .thenThrow(new BusinessException(reason));
        String base = paperDraft(account);
        var proof = paperProof(base, device, member, 1);
        String key = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            var failed = post(base + "/execute", proof, key);
            assertThat(failed.statusCode()).isEqualTo(422);
            assertThat(body(failed).path("code").asText()).isEqualTo(reason.code());
        }
        var rejected = body(get(base + "/execution", access));
        assertThat(rejected.path("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.path("failureCode").asText()).isEqualTo(reason.code());
        verify(accounts).submitPaper(any(), any(), any(), anyBoolean(), any(), any(), any());
    }

    private String paperDraft(String account) throws Exception {
        String path = "/api/v1/accounts/" + account + "/order-drafts";
        var draft = post(
                path,
                Map.of(
                        "symbol",
                        "005930",
                        "side",
                        "BUY",
                        "orderType",
                        "LIMIT",
                        "limitPrice",
                        "70000",
                        "quantity",
                        "2"));
        assertThat(draft.statusCode()).isEqualTo(200);
        return path + "/" + body(draft).path("draftId").asText();
    }

    private Map<String, Object> paperProof(String base, PasskeyDevice device, String member, long counter)
            throws Exception {
        var challenge = post(base + "/approval/options", Map.of());
        assertThat(challenge.statusCode()).isEqualTo(200);
        var options = body(challenge);
        return finish(
                options,
                device.assertion(options.path("publicKey").path("challenge").asText(), ORIGIN, member, counter, true));
    }

    @Test
    void orderAssertionChecksBindingOnceAndAdvancesCounter() throws Exception {
        var device = new PasskeyDevice();
        String member = signup(email(), device)
                .path("authentication")
                .path("member")
                .path("id")
                .asText();
        String action = "buy:" + "a".repeat(350);
        var options = orders.options(member, "session", action);
        var credential =
                json.readTree(device.assertion((String) options.publicKey().get("challenge"), ORIGIN, member, 1, true));
        String id = options.ceremonyId();
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> orders.verify(member, "another", action, id, credential))
                .extracting(BusinessException::code)
                .isEqualTo("PASSKEY_FLOW_EXPIRED");
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> orders.verify(member, "session", action + "x", id, credential))
                .extracting(BusinessException::code)
                .isEqualTo("PASSKEY_FLOW_EXPIRED");
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> orders.verify("another", "session", action, id, credential))
                .extracting(BusinessException::code)
                .isEqualTo("PASSKEY_FLOW_EXPIRED");
        orders.verify(member, "session", action, id, credential);
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> orders.verify(member, "session", action, id, credential))
                .extracting(BusinessException::code)
                .isEqualTo("PASSKEY_FLOW_EXPIRED");

        var next = orders.options(member, "session", action);
        var staleCounter =
                json.readTree(device.assertion((String) next.publicKey().get("challenge"), ORIGIN, member, 1, true));
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> orders.verify(member, "session", action, next.ceremonyId(), staleCounter))
                .extracting(BusinessException::code)
                .isEqualTo("PASSKEY_VERIFICATION_FAILED");
        assertThatExceptionOfType(BusinessException.class)
                .isThrownBy(() -> orders.verify(member, "session", action, next.ceremonyId(), staleCounter))
                .extracting(BusinessException::code)
                .isEqualTo("PASSKEY_FLOW_EXPIRED");
    }

    @Test
    void signupPasskeyLoginAndImmediateLogoutUseRealStores() throws Exception {
        String email = email();
        var device = new PasskeyDevice();
        var enrolled = signup(email, device);
        assertThat(enrolled.path("recoveryCodes").size()).isEqualTo(8);
        String memberId =
                enrolled.path("authentication").path("member").path("id").asText();
        assertThat(members.findById(memberId).orElseThrow().investmentProfileConsent())
                .isFalse();
        assertThat(get("/api/v1/members/me", access).statusCode()).isEqualTo(200);
        String old = access;
        assertThat(post("/api/v1/auth/logout", Map.of()).statusCode()).isEqualTo(204);
        assertThat(get("/api/v1/members/me", old).statusCode()).isEqualTo(401);
        var options = body(post("/api/v1/auth/passkeys/login/options", Map.of()));
        var signed = post(
                "/api/v1/auth/passkeys/login",
                finish(
                        options,
                        device.assertion(
                                options.path("publicKey").path("challenge").asText(), ORIGIN, memberId, 1, true)));
        assertThat(signed.statusCode()).isEqualTo(200);
        assertThat(signed.body()).doesNotContain("credentialRecord", "recoveryCodes", "passwordHash");
    }

    @Test
    void recoveryRequiresTwoProofsAndRevokesOldKeysCodesAndAccess() throws Exception {
        String email = email();
        var previous = new PasskeyDevice();
        var enrolled = signup(email, previous);
        String id = enrolled.path("authentication").path("member").path("id").asText(), old = access;
        String code = enrolled.path("recoveryCodes").path(0).asText();
        assertThat(code).matches("[a-f0-9]{4}(?:-[a-f0-9]{4}){7}");
        mail(email, "RECOVER");
        confirm(email);
        assertThat(post("/api/v1/auth/passkeys/recover/options", Map.of("recoveryCode", "0".repeat(32)))
                        .statusCode())
                .isEqualTo(400);
        var options = body(post("/api/v1/auth/passkeys/recover/options", Map.of("recoveryCode", code)));
        var next = new PasskeyDevice();
        var recovered = post(
                "/api/v1/auth/passkeys/register",
                finish(
                        options,
                        next.registration(
                                options.path("publicKey").path("challenge").asText(), ORIGIN, true)));
        assertThat(recovered.statusCode()).isEqualTo(200);
        assertThat(get("/api/v1/members/me", old).statusCode()).isEqualTo(401);
        var login = body(post("/api/v1/auth/passkeys/login/options", Map.of()));
        assertThat(post(
                                "/api/v1/auth/passkeys/login",
                                finish(
                                        login,
                                        previous.assertion(
                                                login.path("publicKey")
                                                        .path("challenge")
                                                        .asText(),
                                                ORIGIN,
                                                id,
                                                1,
                                                true)))
                        .statusCode())
                .isEqualTo(401);
        login = body(post("/api/v1/auth/passkeys/login/options", Map.of()));
        assertThat(post(
                                "/api/v1/auth/passkeys/login",
                                finish(
                                        login,
                                        next.assertion(
                                                login.path("publicKey")
                                                        .path("challenge")
                                                        .asText(),
                                                ORIGIN,
                                                id,
                                                1,
                                                true)))
                        .statusCode())
                .isEqualTo(200);
        mail(email, "RECOVER");
        confirm(email);
        assertThat(post("/api/v1/auth/passkeys/recover/options", Map.of("recoveryCode", code))
                        .statusCode())
                .isEqualTo(400);
    }

    @Test
    void emailLinksRequireExplicitPostAndAreInvalidatedOnResendAndConsumption() throws Exception {
        String email = email();
        mail(email, "SIGNUP");
        String old = mailToken(email);
        assertThat(get("/api/v1/auth/passkeys/email/confirm", null).statusCode())
                .isEqualTo(401);
        assertThat(members.findByEmail(email)).isEmpty();
        mail(email, "SIGNUP");
        String latest = mailToken(email);
        assertThat(latest).isNotEqualTo(old);
        assertThat(post("/api/v1/auth/passkeys/email/confirm", Map.of("token", old))
                        .statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/auth/passkeys/email/confirm", Map.of("token", latest))
                        .statusCode())
                .isEqualTo(200);
        assertThat(post("/api/v1/auth/passkeys/email/confirm", Map.of("token", latest))
                        .statusCode())
                .isEqualTo(400);
        assertThat(members.findByEmail(email)).isEmpty();
        assertThat(post(
                                "/api/v1/auth/passkeys/signup/options",
                                Map.of(
                                        "termsAccepted",
                                        false,
                                        "privacyAccepted",
                                        true,
                                        "investmentProfileConsent",
                                        false))
                        .statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/auth/register", Map.of()).statusCode()).isEqualTo(404);
    }

    @Test
    void rejectedUvAndBrowserBindingDoNotAuthorizeTheUser() throws Exception {
        String email = email();
        mail(email, "SIGNUP");
        confirm(email);
        var device = new PasskeyDevice();
        var options = signupOptions();
        assertThat(post(
                                "/api/v1/auth/passkeys/register",
                                finish(
                                        options,
                                        device.registration(
                                                options.path("publicKey")
                                                        .path("challenge")
                                                        .asText(),
                                                ORIGIN,
                                                false)))
                        .statusCode())
                .isEqualTo(401);
        assertThat(members.findByEmail(email)).isEmpty();
        options = signupOptions();
        var done = post(
                "/api/v1/auth/passkeys/register",
                finish(
                        options,
                        device.registration(
                                options.path("publicKey").path("challenge").asText(), ORIGIN, true)));
        assertThat(done.statusCode()).isEqualTo(200);
        String id = body(done).path("authentication").path("member").path("id").asText();
        var assertion = body(post("/api/v1/auth/passkeys/login/options", Map.of()));
        var owner = client;
        client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .build();
        String response =
                device.assertion(assertion.path("publicKey").path("challenge").asText(), ORIGIN, id, 1, true);
        assertThat(post("/api/v1/auth/passkeys/login", finish(assertion, response))
                        .statusCode())
                .isEqualTo(400);
        client = owner;
        assertThat(post("/api/v1/auth/passkeys/login", finish(assertion, response))
                        .statusCode())
                .isEqualTo(200);
        assertThat(post("/api/v1/auth/passkeys/login", finish(assertion, response))
                        .statusCode())
                .isEqualTo(400);
    }

    @Test
    void codeReissueRequiresBearerAndFreshProofAndInvalidatesOldCodesAndSessions() throws Exception {
        var device = new PasskeyDevice();
        var enrolled = signup(email(), device);
        String memberId =
                enrolled.path("authentication").path("member").path("id").asText();
        String previousCode = enrolled.path("recoveryCodes").path(0).asText();
        String previousAccess = access;
        access = null;
        assertThat(post("/api/v1/members/security/recovery-codes/options", Map.of())
                        .statusCode())
                .isEqualTo(401);
        access = previousAccess;
        var options = body(post("/api/v1/members/security/recovery-codes/options", Map.of()));
        assertThat(options.path("publicKey").path("allowCredentials").size()).isEqualTo(1);
        var result = post(
                "/api/v1/members/security/recovery-codes/confirm",
                finish(
                        options,
                        device.assertion(
                                options.path("publicKey").path("challenge").asText(), ORIGIN, memberId, 1, true)));
        assertThat(result.statusCode()).isEqualTo(200);
        assertThat(body(result).path("recoveryCodes").size()).isEqualTo(8);
        assertThat(get("/api/v1/members/me", previousAccess).statusCode()).isEqualTo(401);
        assertThat(codes.findById(com.imhear.backend.domain.member.domain.VerificationTokens.hash(
                        "recovery:" + memberId + ":" + previousCode.replace("-", ""))))
                .isEmpty();
        var security = body(get("/v3/api-docs", null))
                .path("paths")
                .path("/api/v1/members/security/recovery-codes/confirm")
                .path("post")
                .path("security");
        assertThat(security.size()).isEqualTo(1);
        assertThat(security.path(0).has("accessToken")).isTrue();
        assertThat(security.path(0).has("csrf")).isTrue();
    }

    @Test
    void expiredChallengesCannotAuthenticate() throws Exception {
        var options = body(post("/api/v1/auth/passkeys/login/options", Map.of()));
        String ceremony = options.path("ceremonyId").asText();
        var redis = new StringRedisTemplate(redisFactory);
        redis.expire(
                RUN + ":{journeys}:ceremony:"
                        + com.imhear.backend.domain.member.domain.VerificationTokens.hash(ceremony),
                Duration.ZERO);
        assertThat(post("/api/v1/auth/passkeys/login", Map.of("ceremonyId", ceremony, "credential", Map.of()))
                        .statusCode())
                .isEqualTo(400);
    }

    @Test
    void emailAndConfirmedSignupFlowHonorRealRedisExpiration() throws Exception {
        var redis = new StringRedisTemplate(redisFactory);
        String mailEmail = email();
        mail(mailEmail, "SIGNUP");
        String token = mailToken(mailEmail);
        String mailKey =
                RUN + ":{journeys}:mail:" + com.imhear.backend.domain.member.domain.VerificationTokens.hash(token);
        assertThat(redis.getExpire(mailKey)).isBetween(1L, 900L);
        redis.expire(mailKey, Duration.ZERO);
        var expiredMail = post("/api/v1/auth/passkeys/email/confirm", Map.of("token", token));
        assertThat(expiredMail.statusCode()).isEqualTo(400);
        assertThat(body(expiredMail).path("code").asText()).isEqualTo("PASSKEY_FLOW_EXPIRED");
        assertThat(members.findByEmail(mailEmail)).isEmpty();

        String signupEmail = email();
        mail(signupEmail, "SIGNUP");
        confirm(signupEmail);
        var cookies = ((CookieManager) client.cookieHandler().orElseThrow())
                .getCookieStore()
                .getCookies();
        String secret = cookies.stream()
                .filter(cookie -> cookie.getName().equals("IMHEAR_FLOW"))
                .findFirst()
                .orElseThrow()
                .getValue();
        String flowKey =
                RUN + ":{journeys}:flow:" + com.imhear.backend.domain.member.domain.VerificationTokens.hash(secret);
        assertThat(redis.getExpire(flowKey)).isBetween(1L, 600L);
        redis.expire(flowKey, Duration.ZERO);
        var expiredSignup = post("/api/v1/auth/password/signup", passwordSignup("12345678"));
        assertThat(expiredSignup.statusCode()).isEqualTo(400);
        assertThat(body(expiredSignup).path("code").asText()).isEqualTo("PASSKEY_FLOW_EXPIRED");
        assertThat(members.findByEmail(signupEmail)).isEmpty();
    }

    @Test
    void unknownRecoveryEmailHasTheSameConfirmationFlowWithoutCreatingAnAccount() throws Exception {
        String email = email();
        mail(email, "RECOVER");
        confirm(email);
        assertThat(post("/api/v1/auth/passkeys/recover/options", Map.of("recoveryCode", "0".repeat(32)))
                        .statusCode())
                .isEqualTo(400);
        assertThat(members.findByEmail(email)).isEmpty();
    }

    @Test
    void passwordSignupNeedsEmailAndConsentButNotPasskeysOrRecoveryCodes() throws Exception {
        String email = email();
        assertThat(post("/api/v1/auth/password/signup", passwordSignup("12345678"))
                        .statusCode())
                .isEqualTo(400);
        mail(email, "SIGNUP");
        confirm(email);
        assertThat(post("/api/v1/auth/password/signup", passwordSignup("1234567"))
                        .statusCode())
                .isEqualTo(400);
        var invalidConsent = new HashMap<>(passwordSignup("12345678"));
        invalidConsent.put("termsAccepted", false);
        assertThat(post("/api/v1/auth/password/signup", invalidConsent).statusCode())
                .isEqualTo(400);
        var response = post("/api/v1/auth/password/signup", passwordSignup("12345678"));
        assertThat(response.statusCode()).isEqualTo(200);
        var result = body(response);
        access = result.path("accessToken").asText();
        String id = result.path("member").path("id").asText();
        assertThat(result.has("recoveryCodes")).isFalse();
        assertThat(codes.findAll().stream().filter(c -> c.memberId().equals(id)))
                .isEmpty();
        assertThat(body(get("/api/v1/members/security/passkeys", access))
                        .path("passkeyRegistered")
                        .asBoolean())
                .isFalse();
        assertThat(get("/api/v1/members/me", access).statusCode()).isEqualTo(200);
        assertThat(post("/api/v1/auth/password/signup", passwordSignup("12345678"))
                        .statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/auth/logout", Map.of()).statusCode()).isEqualTo(204);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", email, "password", "bad-password"))
                        .statusCode())
                .isEqualTo(401);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", email, "password", "12345678"))
                        .statusCode())
                .isEqualTo(200);
    }

    @Test
    void duplicateSignupKeepsVerifiedFlowAndNeverReplacesExistingCredentials() throws Exception {
        String email = email();
        createPasswordMember(email);
        String memberId = members.findByEmail(email).orElseThrow().id();
        assertThat(post("/api/v1/auth/logout", Map.of()).statusCode()).isEqualTo(204);
        access = null;
        // 이메일 소유 확인 전에는 기존 회원 여부를 공개하지 않는다.
        mail(email, "SIGNUP");
        assertThat(get("/api/v1/auth/passkeys/flow", null).statusCode()).isEqualTo(400);
        confirm(email);
        var flow = body(get("/api/v1/auth/passkeys/flow", null));
        assertThat(flow.path("alreadyRegistered").asBoolean()).isTrue();
        assertThat(flow.path("purpose").asText()).isEqualTo("SIGNUP");
        for (int attempt = 0; attempt < 2; attempt++) {
            var duplicate = post("/api/v1/auth/password/signup", passwordSignup("different-password"));
            assertThat(duplicate.statusCode()).isEqualTo(409);
            assertThat(body(duplicate).path("code").asText()).isEqualTo("ACCOUNT_ALREADY_REGISTERED");
            assertThat(get("/api/v1/auth/passkeys/flow", null).statusCode()).isEqualTo(200);
        }
        assertThat(members.findByEmail(email).orElseThrow().id()).isEqualTo(memberId);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", email, "password", "different-password"))
                        .statusCode())
                .isEqualTo(401);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", email, "password", "12345678"))
                        .statusCode())
                .isEqualTo(200);
    }

    @Test
    void firstPasskeyIsOptionalRequiresPasswordAndCannotBeAddedWithOnlyStolenBearer() throws Exception {
        String email = email();
        createPasswordMember(email);
        String previousAccess = access;
        assertThat(get("/api/v1/accounts/private", access).statusCode()).isEqualTo(403);
        assertThat(body(get("/api/v1/accounts/private", access)).path("code").asText())
                .isEqualTo("PASSKEY_REQUIRED");
        access = null;
        assertThat(post("/api/v1/members/security/passkeys/options", Map.of("password", "12345678"))
                        .statusCode())
                .isEqualTo(401);
        access = previousAccess;
        assertThat(post("/api/v1/members/security/passkeys/options", Map.of("password", "wrong-password"))
                        .statusCode())
                .isEqualTo(401);
        var options = body(post("/api/v1/members/security/passkeys/options", Map.of("password", "12345678")));
        var device = new PasskeyDevice();
        var finish = finish(
                options,
                device.registration(options.path("publicKey").path("challenge").asText(), ORIGIN, true));
        var owner = client;
        client = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .build();
        assertThat(post("/api/v1/members/security/passkeys/confirm", finish).statusCode())
                .isEqualTo(400);
        client = owner;
        var result = post("/api/v1/members/security/passkeys/confirm", finish);
        assertThat(result.statusCode()).isEqualTo(200);
        access = body(result).path("accessToken").asText();
        assertThat(get("/api/v1/members/me", previousAccess).statusCode()).isEqualTo(401);
        assertThat(body(get("/api/v1/members/security/passkeys", access))
                        .path("passkeyRegistered")
                        .asBoolean())
                .isTrue();
        assertThat(post("/api/v1/members/security/passkeys/options", Map.of("password", "12345678"))
                        .statusCode())
                .isEqualTo(409);
        assertThat(get("/api/v1/accounts/private", access).statusCode()).isEqualTo(404);
        var blockedOrder = post("/api/v1/orders", Map.of());
        assertThat(blockedOrder.statusCode()).isEqualTo(403);
        assertThat(body(blockedOrder).path("code").asText()).isEqualTo("PASSKEY_REAUTHENTICATION_REQUIRED");
        assertThat(post("/api/v1/auth/password/login", Map.of("email", email, "password", "12345678"))
                        .statusCode())
                .isEqualTo(200);
        var schema = body(get("/v3/api-docs", null))
                .path("paths")
                .path("/api/v1/members/security/passkeys/confirm")
                .path("post")
                .path("security");
        assertThat(schema.size()).isEqualTo(1);
        assertThat(schema.path(0).has("csrf") && schema.path(0).has("accessToken"))
                .isTrue();
    }

    @Test
    void passwordResetRevokesTokensButDoesNotDeleteOrReplaceExistingPasskeys() throws Exception {
        String email = email();
        createPasswordMember(email);
        var device = new PasskeyDevice();
        var options = body(post("/api/v1/members/security/passkeys/options", Map.of("password", "12345678")));
        var enrolled = post(
                "/api/v1/members/security/passkeys/confirm",
                finish(
                        options,
                        device.registration(
                                options.path("publicKey").path("challenge").asText(), ORIGIN, true)));
        assertThat(enrolled.statusCode()).isEqualTo(200);
        access = body(enrolled).path("accessToken").asText();
        String previousAccess = access;
        mail(email, "PASSWORD_RESET");
        confirm(email);
        assertThat(body(get("/api/v1/auth/passkeys/flow", null)).path("purpose").asText())
                .isEqualTo("PASSWORD_RESET");
        assertThat(post("/api/v1/auth/passkeys/recover/options", Map.of("recoveryCode", "0".repeat(32)))
                        .statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/auth/password/reset", passwordReset("1234567")).statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/auth/password/reset", passwordReset("new-password-123"))
                        .statusCode())
                .isEqualTo(204);
        assertThat(get("/api/v1/members/me", previousAccess).statusCode()).isEqualTo(401);
        assertThat(post("/api/v1/auth/password/reset", passwordReset("new-password-123"))
                        .statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", email, "password", "12345678"))
                        .statusCode())
                .isEqualTo(401);
        var login = post("/api/v1/auth/password/login", Map.of("email", email, "password", "new-password-123"));
        assertThat(login.statusCode()).isEqualTo(200);
        access = body(login).path("accessToken").asText();
        assertThat(body(get("/api/v1/members/security/passkeys", access))
                        .path("passkeyRegistered")
                        .asBoolean())
                .isTrue();
        assertThat(post("/api/v1/members/security/passkeys/options", Map.of("password", "new-password-123"))
                        .statusCode())
                .isEqualTo(409);
    }

    @Test
    void missingResetAccountIsDisclosedOnlyAfterEmailProofAndDoesNotConsumeFlow() throws Exception {
        String email = email();
        var unverified = post("/api/v1/auth/password/reset", passwordReset("new-password-123"));
        assertThat(unverified.statusCode()).isEqualTo(400);
        assertThat(body(unverified).path("code").asText()).isEqualTo("PASSKEY_FLOW_EXPIRED");
        mail(email, "PASSWORD_RESET");
        confirm(email);
        for (int attempt = 0; attempt < 2; attempt++) {
            var missing = post("/api/v1/auth/password/reset", passwordReset("new-password-123"));
            assertThat(missing.statusCode()).isEqualTo(404);
            assertThat(body(missing).path("code").asText()).isEqualTo("ACCOUNT_NOT_FOUND");
            assertThat(get("/api/v1/auth/passkeys/flow", null).statusCode()).isEqualTo(200);
        }
        assertThat(members.findByEmail(email)).isEmpty();
    }

    @Test
    void signupCannotApplyTheFirstTabsPasswordToAnotherTabsConfirmedEmail() throws Exception {
        String first = email(), second = email();
        mail(first, "SIGNUP");
        confirm(first);
        var firstInput = passwordSignup("first-password-123");
        mail(second, "SIGNUP");
        confirm(second);
        var mismatch = post("/api/v1/auth/password/signup", firstInput);
        assertThat(mismatch.statusCode()).isEqualTo(409);
        assertThat(body(mismatch).path("code").asText()).isEqualTo("EMAIL_VERIFICATION_CONTEXT_MISMATCH");
        assertThat(members.findByEmail(first)).isEmpty();
        assertThat(members.findByEmail(second)).isEmpty();
        assertThat(post("/api/v1/auth/password/signup", passwordSignup("second-password-123"))
                        .statusCode())
                .isEqualTo(200);
        assertThat(members.findByEmail(first)).isEmpty();
        assertThat(members.findByEmail(second)).isPresent();
    }

    @Test
    void resetCannotChangeAnotherTabsAccountOrConsumeItsConfirmation() throws Exception {
        String first = email(), second = email();
        createPasswordMember(first);
        createPasswordMember(second);
        mail(first, "PASSWORD_RESET");
        confirm(first);
        var firstInput = passwordReset("replacement-password-123");
        mail(second, "PASSWORD_RESET");
        confirm(second);
        var mismatch = post("/api/v1/auth/password/reset", firstInput);
        assertThat(mismatch.statusCode()).isEqualTo(409);
        assertThat(body(mismatch).path("code").asText()).isEqualTo("EMAIL_VERIFICATION_CONTEXT_MISMATCH");
        assertThat(post("/api/v1/auth/password/login", Map.of("email", first, "password", "12345678"))
                        .statusCode())
                .isEqualTo(200);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", second, "password", "12345678"))
                        .statusCode())
                .isEqualTo(200);
        assertThat(post("/api/v1/auth/password/reset", passwordReset("second-new-password-123"))
                        .statusCode())
                .isEqualTo(204);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", first, "password", "12345678"))
                        .statusCode())
                .isEqualTo(200);
        assertThat(post("/api/v1/auth/password/login", Map.of("email", second, "password", "second-new-password-123"))
                        .statusCode())
                .isEqualTo(200);
    }

    @Test
    void legacyFlowsWithoutTargetBindingRequireNewEmailVerification() throws Exception {
        String email = email();
        mail(email, "SIGNUP");
        confirm(email);
        var redis = new StringRedisTemplate(redisFactory);
        String secret = ((CookieManager) client.cookieHandler().orElseThrow())
                .getCookieStore().getCookies().stream()
                        .filter(cookie -> cookie.getName().equals("IMHEAR_FLOW"))
                        .findFirst()
                        .orElseThrow()
                        .getValue();
        String key =
                RUN + ":{journeys}:flow:" + com.imhear.backend.domain.member.domain.VerificationTokens.hash(secret);
        var existing = json.readValue(
                redis.opsForValue().get(key), com.imhear.backend.domain.member.domain.PasskeyState.class);
        var legacy = new com.imhear.backend.domain.member.domain.PasskeyState(
                existing.kind(), existing.email(), existing.memberId(), "", "", "", false, "");
        redis.opsForValue().set(key, json.writeValueAsString(legacy), Duration.ofMinutes(10));
        var response = get("/api/v1/auth/passkeys/flow", null);
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(body(response).path("code").asText()).isEqualTo("PASSKEY_FLOW_EXPIRED");
        assertThat(members.findByEmail(email)).isEmpty();
    }

    @Test
    void newPasswordLoginMeetsLocalLatencyBudget() throws Exception {
        String email = email();
        createPasswordMember(email);
        var times = new ArrayList<Long>();
        for (int i = 0; i < 8; i++) {
            long start = System.nanoTime();
            assertThat(post("/api/v1/auth/password/login", Map.of("email", email, "password", "12345678"))
                            .statusCode())
                    .isEqualTo(200);
            if (i >= 2) times.add((System.nanoTime() - start) / 1_000_000);
        }
        times.sort(Long::compare);
        System.out.printf(
                "password_signup_login_local samples=6 warmup=2 concurrency=1 p50_ms=%d p95_ms=%d errors=0%n",
                times.get(2), times.get(5));
        assertThat(times.get(5)).isLessThan(1500);
    }

    private Map<String, Object> passwordSignup(String password) {
        return Map.of(
                "verificationId",
                verificationId,
                "password",
                password,
                "termsAccepted",
                true,
                "privacyAccepted",
                true,
                "investmentProfileConsent",
                false);
    }

    private Map<String, Object> passwordReset(String password) {
        return Map.of("verificationId", verificationId, "password", password);
    }

    private void createPasswordMember(String email) throws Exception {
        mail(email, "SIGNUP");
        confirm(email);
        var response = post("/api/v1/auth/password/signup", passwordSignup("12345678"));
        assertThat(response.statusCode()).isEqualTo(200);
        access = body(response).path("accessToken").asText();
    }

    private JsonNode signup(String email, PasskeyDevice device) throws Exception {
        mail(email, "SIGNUP");
        confirm(email);
        var options = signupOptions();
        var result = post(
                "/api/v1/auth/passkeys/register",
                finish(
                        options,
                        device.registration(
                                options.path("publicKey").path("challenge").asText(), ORIGIN, true)));
        assertThat(result.statusCode()).isEqualTo(200);
        var value = body(result);
        access = value.path("authentication").path("accessToken").asText();
        return value;
    }

    private JsonNode signupOptions() throws Exception {
        var response = post(
                "/api/v1/auth/passkeys/signup/options",
                Map.of("termsAccepted", true, "privacyAccepted", true, "investmentProfileConsent", false));
        assertThat(response.statusCode()).isEqualTo(200);
        return body(response);
    }

    private Map<String, Object> finish(JsonNode options, String credential) {
        return Map.of("ceremonyId", options.path("ceremonyId").asText(), "credential", json.readTree(credential));
    }

    private void mail(String email, String purpose) throws Exception {
        assertThat(post("/api/v1/auth/passkeys/email", Map.of("email", email, "purpose", purpose))
                        .statusCode())
                .isEqualTo(202);
    }

    private void confirm(String email) throws Exception {
        var response = post("/api/v1/auth/passkeys/email/confirm", Map.of("token", mailToken(email)));
        assertThat(response.statusCode()).isEqualTo(200);
        verificationId = body(response).path("verificationId").asText();
        assertThat(verificationId).matches("[A-Za-z0-9_-]{43}");
    }

    private static String email() {
        return "passkey-" + UUID.randomUUID() + "@example.com";
    }

    private HttpResponse<String> get(String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, Object value) throws Exception {
        return post(
                path, value, path.endsWith("/order-drafts") ? UUID.randomUUID().toString() : null);
    }

    private HttpResponse<String> post(String path, Object value, String key) throws Exception {
        String csrf = body(get("/api/v1/auth/csrf", null)).path("token").asText();
        return client.send(postRequest(path, value, key, csrf), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest postRequest(String path, Object value, String key, String csrf) {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(path.endsWith("/execute") ? 30 : 10))
                .header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", csrf);
        if (!path.startsWith("/api/v1/auth/") && access != null) builder.header("Authorization", "Bearer " + access);
        if (key != null) builder.header("Idempotency-Key", key);
        return builder.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(value)))
                .build();
    }

    private JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    private String mailToken(String email) throws Exception {
        var mailbox = HttpClient.newHttpClient();
        var index = json.readTree(mailbox.send(
                                HttpRequest.newBuilder(URI.create("http://127.0.0.1:18035/api/v1/messages"))
                                        .GET()
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body())
                .path("messages");
        for (var row : index)
            if (email.equals(row.path("To").path(0).path("Address").asText())) {
                var detail = json.readTree(mailbox.send(
                                HttpRequest.newBuilder(URI.create("http://127.0.0.1:18035/api/v1/message/"
                                                + row.path("ID").asText()))
                                        .GET()
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body());
                var match = Pattern.compile("/auth/confirm#token=([A-Za-z0-9_-]{43})")
                        .matcher(detail.path("Text").asText());
                if (match.find()) return match.group(1);
            }
        throw new AssertionError("Verification email missing");
    }
}
