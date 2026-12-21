package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.member.domain.Member;
import com.imhear.backend.domain.member.domain.VerificationTokens;
import com.imhear.backend.domain.member.repository.EmailCredentialRepository;
import com.imhear.backend.domain.member.repository.MemberRepository;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.*;

@EnabledIfEnvironmentVariable(named = "MEMBER_INTEGRATION", matches = "true")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "member.enabled=true",
            "member.password-enabled=true",
            "member.passkeys.enabled=false",
            "member.cookie-secure=false",
            "member.mail-starttls=false",
            "server.forward-headers-strategy=none"
        })
class MemberIntegrationTests {
    private static final String RUN = "imhear:test:" + UUID.randomUUID();

    @Value("${local.server.port}")
    int port;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    MemberRepository members;

    @Autowired
    org.springframework.data.redis.connection.RedisConnectionFactory redisConnectionFactory;

    @Autowired
    EmailCredentialRepository credentials;

    private CookieManager cookies;
    private HttpClient client;
    private String csrf;
    private String accessToken;

    @Autowired
    com.imhear.backend.domain.member.repository.RedisTokenGrantStore tokenStore;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("member.rate-limit-namespace", () -> RUN + ":limits");
        registry.add("member.tokens.namespace", () -> RUN + ":tokens");
        registry.add("member.tokens.issuer", () -> fixtures.auth.TestJwtKeys.settings()
                .issuer());
        registry.add("member.tokens.audience", () -> fixtures.auth.TestJwtKeys.settings()
                .audience());
        registry.add("member.tokens.key-id", () -> fixtures.auth.TestJwtKeys.settings()
                .keyId());
        registry.add("member.tokens.private-key-file", () -> fixtures.auth.TestJwtKeys.settings()
                .privateKeyFile());
        registry.add("member.tokens.public-jwks-file", () -> fixtures.auth.TestJwtKeys.settings()
                .publicJwksFile());
        registry.add(
                "member.db-url", () -> env("MEMBER_TEST_DB_URL", "jdbc:mysql://127.0.0.1:13316/imhear_member_test"));
        registry.add("member.db-user", () -> env("MEMBER_DB_USER", "imhear_member"));
        registry.add("member.db-password", () -> env("MEMBER_DB_PASSWORD", ""));
        registry.add("member.redis-host", () -> env("MEMBER_REDIS_HOST", "127.0.0.1"));
        registry.add("member.redis-port", () -> env("MEMBER_REDIS_PORT", "16389"));
        registry.add("member.redis-password", () -> env("MEMBER_REDIS_PASSWORD", ""));
        registry.add("member.redis-database", () -> "15");
        registry.add("member.mail-port", () -> env("MEMBER_MAIL_PORT", "11035"));
    }

    static String env(String key, String fallback) {
        return System.getenv().getOrDefault(key, fallback);
    }

    @BeforeEach
    void client() throws Exception {
        accessToken = null;
        var redis = new org.springframework.data.redis.core.StringRedisTemplate(redisConnectionFactory);
        var options = org.springframework.data.redis.core.ScanOptions.scanOptions()
                .match(RUN + ":limits:*")
                .count(100)
                .build();
        try (var cursor = redis.scan(options)) {
            var ownKeys = new ArrayList<String>();
            cursor.forEachRemaining(key -> {
                if (key.startsWith(RUN + ":limits:")) {
                    ownKeys.add(key);
                }
            });
            if (!ownKeys.isEmpty()) {
                redis.delete(ownKeys);
            }
        }
        cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        client = HttpClient.newBuilder()
                .cookieHandler(cookies)
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        refreshCsrf();
    }

    @Test
    void signupVerifyLoginMeAndLogoutUseRealStoresAndMail() throws Exception {
        String email = email();
        assertThat(post("/register", registration(email, false)).statusCode()).isEqualTo(202);
        assertThat(members.findByEmail(email).orElseThrow().status()).isEqualTo(Member.Status.PENDING);
        assertThat(login(email).statusCode()).isEqualTo(401);
        String token = mailToken(email);
        assertThat(credentials
                        .findById(members.findByEmail(email).orElseThrow().id())
                        .orElseThrow()
                        .passwordHash())
                .startsWith("$argon2id$");
        assertThat(post("/email-verifications/confirm", Map.of("token", token)).statusCode())
                .isEqualTo(204);
        var signedIn = login(email);
        assertThat(signedIn.statusCode()).isEqualTo(200);
        assertThat(json(signedIn).path("tokenType").asText()).isEqualTo("Bearer");
        assertThat(json(signedIn).path("expiresIn").asInt()).isEqualTo(300);
        assertThat(signedIn.headers().allValues("set-cookie").toString())
                .contains("HttpOnly", "SameSite=Strict")
                .doesNotContain("IMHEAR_SESSION", "JSESSIONID");
        assertThat(signedIn.body()).doesNotContain("refreshToken", "$argon2", "passwordHash");
        String oldAccess = accessToken;
        var me = get("/api/v1/members/me");
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(json(me).path("email").asText()).isEqualTo(email);
        assertThat(json(me).path("investmentProfileConsent").asBoolean()).isFalse();
        assertThat(me.body()).doesNotContain("password", "token", "ROLE_", "$argon");
        // Refresh 쿠키만으로 개인 API에 접근할 수 없다.
        assertThat(withToken("/api/v1/members/me", null).statusCode()).isEqualTo(401);
        assertThat(post("/logout", Map.of()).statusCode()).isEqualTo(403);
        refreshCsrf();
        assertThat(post("/logout", Map.of()).statusCode()).isEqualTo(204);
        assertThat(withToken("/api/v1/members/me", oldAccess).statusCode()).isEqualTo(401);
    }

    @Test
    void eightCharacterPasswordWorksFromRegistrationThroughLogin() throws Exception {
        String email = email();
        String password = "abcd1234";
        var input = registration(email, false);
        input.put("password", "a".repeat(7));
        assertThat(post("/register", input).statusCode()).isEqualTo(400);
        assertThat(members.findByEmail(email)).isEmpty();
        input.put("password", password);
        assertThat(post("/register", input).statusCode()).isEqualTo(202);
        String token = mailToken(email);
        assertThat(post("/email-verifications/confirm", Map.of("token", token, "password", "a".repeat(7)))
                        .statusCode())
                .isEqualTo(400);
        assertThat(members.findByEmail(email).orElseThrow().status()).isEqualTo(Member.Status.PENDING);
        assertThat(post("/email-verifications/confirm", Map.of("token", token, "password", password))
                        .statusCode())
                .isEqualTo(204);
        assertThat(post("/login", Map.of("email", email, "password", password)).statusCode())
                .isEqualTo(200);
        assertThat(get("/api/v1/members/me").statusCode()).isEqualTo(200);
    }

    @Test
    void resendInvalidatesPreviousCodeAndCodeCanBeConsumedOnlyOnce() throws Exception {
        String email = email();
        post("/register", registration(email, true));
        String oldToken = mailToken(email);
        assertThat(post("/email-verifications", Map.of("email", email)).statusCode())
                .isEqualTo(202);
        String token = mailToken(email);
        assertThat(token).isNotEqualTo(oldToken);
        assertThat(post("/email-verifications/confirm", Map.of("token", oldToken))
                        .statusCode())
                .isEqualTo(400);
        assertThat(post("/email-verifications/confirm", Map.of("token", token)).statusCode())
                .isEqualTo(204);
        assertThat(post("/email-verifications/confirm", Map.of("token", token)).statusCode())
                .isEqualTo(400);
    }

    @Test
    void verificationExpiryIsEnforcedAtDatabaseBoundary() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        String token = mailToken(email);
        try (var connection = DriverManager.getConnection(
                        env("MEMBER_TEST_DB_URL", "jdbc:mysql://127.0.0.1:13316/imhear_member_test"),
                        env("MEMBER_DB_USER", "imhear_member"),
                        env("MEMBER_DB_PASSWORD", ""));
                var statement = connection.prepareStatement(
                        "update email_verifications set expires_at = '2000-01-01 00:00:00' where token_hash = ?")) {
            statement.setString(1, VerificationTokens.hash(token));
            assertThat(statement.executeUpdate()).isEqualTo(1);
        }
        assertThat(post("/email-verifications/confirm", Map.of("token", token)).statusCode())
                .isEqualTo(400);
        assertThat(login(email).statusCode()).isEqualTo(401);
    }

    @Test
    void competingVerificationRequestsAllowExactlyOneSuccess() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        String token = mailToken(email);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() ->
                    post("/email-verifications/confirm", Map.of("token", token)).statusCode());
            var second = executor.submit(() ->
                    post("/email-verifications/confirm", Map.of("token", token)).statusCode());
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(204, 400);
        }
    }

    @Test
    void duplicateSignupDoesNotReplaceCredentialsOrExposeMembership() throws Exception {
        String email = email();
        assertThat(post("/register", registration(email, false)).statusCode()).isEqualTo(202);
        var before = members.findByEmail(email).orElseThrow();
        String beforeHash = credentials.findById(before.id()).orElseThrow().passwordHash();
        var duplicate = registration(email.toUpperCase(Locale.ROOT), true);
        duplicate.put("password", "a different very long password");
        assertThat(post("/register", duplicate).statusCode()).isEqualTo(202);
        var after = members.findByEmail(email).orElseThrow();
        assertThat(after.id()).isEqualTo(before.id());
        assertThat(credentials.findById(after.id()).orElseThrow().passwordHash())
                .isEqualTo(beforeHash);
        assertThat(after.investmentProfileConsent()).isFalse();
        assertThat(post("/email-verifications", Map.of("email", email())).statusCode())
                .isEqualTo(202);
    }

    @Test
    void csrfAndRateLimitAreEnforcedBeforeExpensiveAuthentication() throws Exception {
        String email = email();
        for (int i = 0; i < 10; i++) {
            assertThat(login(email).statusCode()).isEqualTo(401);
        }
        var limited = login(email);
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(json(limited).path("code").asText()).isEqualTo("AUTH_RATE_LIMITED");
        assertThat(limited.body()).doesNotContain(email, "password", "SELECT");
    }

    @Test
    void invalidSignupCannotCreateAMember() throws Exception {
        String email = email();
        var input = registration(email, false);
        input.put("privacyAccepted", false);
        assertThat(post("/register", input).statusCode()).isEqualTo(400);
        assertThat(members.findByEmail(email)).isEmpty();
        input.put("privacyAccepted", true);
        input.put("password", "short");
        var invalid = post("/register", input);
        assertThat(invalid.statusCode()).isEqualTo(400);
        assertThat(invalid.body()).doesNotContain("short", email);
    }

    @Test
    void measuresLoginAndProfileLatencyWithRealMysqlAndRedis() throws Exception {
        var emails = new ArrayList<String>();
        for (int i = 0; i < 3; i++) {
            String email = email();
            emails.add(email);
            post("/register", registration(email, false));
            post("/email-verifications/confirm", Map.of("token", mailToken(email)));
        }
        var loginTimes = new ArrayList<Long>();
        var profileTimes = new ArrayList<Long>();
        for (int i = 0; i < 17; i++) {
            long start = System.nanoTime();
            assertThat(login(emails.get(i % 3)).statusCode()).isEqualTo(200);
            long elapsed = (System.nanoTime() - start) / 1_000_000;
            refreshCsrf();
            if (i >= 2) {
                loginTimes.add(elapsed);
            }
            start = System.nanoTime();
            assertThat(get("/api/v1/members/me").statusCode()).isEqualTo(200);
            if (i >= 2) {
                profileTimes.add((System.nanoTime() - start) / 1_000_000);
            }
        }
        var refreshTimes = new ArrayList<Long>();
        for (int i = 0; i < 17; i++) {
            refreshCsrf();
            long started = System.nanoTime();
            assertThat(post("/refresh", Map.of()).statusCode()).isEqualTo(200);
            if (i >= 2) {
                refreshTimes.add((System.nanoTime() - started) / 1_000_000);
            }
        }
        Collections.sort(refreshTimes);
        System.out.printf(
                "MEMBER_REFRESH_PERFORMANCE samples=15 concurrency=1 p50_ms=%d p95_ms=%d%n",
                refreshTimes.get(7), refreshTimes.get(14));
        assertThat(refreshTimes.get(14)).isLessThan(250L);
        Collections.sort(loginTimes);
        Collections.sort(profileTimes);
        System.out.printf(
                "MEMBER_PERFORMANCE samples=15 concurrency=1 login_p50_ms=%d login_p95_ms=%d me_p50_ms=%d me_p95_ms=%d%n",
                loginTimes.get(7), loginTimes.get(14), profileTimes.get(7), profileTimes.get(14));
        assertThat(loginTimes.get(14)).isLessThan(1500L);
        assertThat(profileTimes.get(14)).isLessThan(250L);
    }

    @Test
    void competingSignupKeepsOneMemberAndOneCredential() throws Exception {
        String email = email();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var one = executor.submit(
                    () -> post("/register", registration(email, false)).statusCode());
            var two = executor.submit(
                    () -> post("/register", registration(email, false)).statusCode());
            assertThat(List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS)))
                    .containsExactly(202, 202);
        }
        assertThat(members.findByEmail(email)).isPresent();
        String token = mailToken(email);
        assertThat(post("/email-verifications/confirm", Map.of("token", token)).statusCode())
                .isEqualTo(204);
    }

    @Test
    void verificationRequiresTheIssuingBrowserSession() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        String token = mailToken(email);
        var other = HttpClient.newBuilder()
                .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
                .build();
        var response = other.send(
                HttpRequest.newBuilder(uri("/api/v1/auth/csrf")).GET().build(), HttpResponse.BodyHandlers.ofString());
        String otherCsrf = json(response).path("token").asText();
        var rejected = other.send(
                HttpRequest.newBuilder(uri("/api/v1/auth/email-verifications/confirm"))
                        .header("Content-Type", "application/json")
                        .header("X-CSRF-TOKEN", otherCsrf)
                        .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(
                                Map.of("token", token, "password", "a sufficiently long password"))))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(rejected.statusCode()).isEqualTo(400);
        assertThat(post("/email-verifications/confirm", Map.of("token", token)).statusCode())
                .isEqualTo(204);
    }

    @Test
    void verificationConfirmsTheOwnersPasswordRatherThanAPreRegisteredPassword() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        String ownerPassword = "the mailbox owner chooses this password";
        assertThat(post("/email-verifications/confirm", Map.of("token", mailToken(email), "password", ownerPassword))
                        .statusCode())
                .isEqualTo(204);
        assertThat(login(email).statusCode()).isEqualTo(401);
        assertThat(post("/login", Map.of("email", email, "password", ownerPassword))
                        .statusCode())
                .isEqualTo(200);
    }

    @Test
    void swaggerIncludesCsrfHeaderAndMemberContracts() throws Exception {
        var schema = json(get("/v3/api-docs"));
        assertThat(schema.path("paths").has("/api/v1/auth/register")).isTrue();
        for (String name : List.of("Register", "Verify")) {
            var password = schema.path("components")
                    .path("schemas")
                    .path(name)
                    .path("properties")
                    .path("password");
            assertThat(password.path("minLength").asInt()).isEqualTo(8);
            assertThat(password.path("maxLength").asInt()).isEqualTo(128);
        }
        assertThat(schema.path("paths").has("/api/v1/members/me")).isTrue();
        var security = schema.path("paths")
                .path("/api/v1/auth/logout-all")
                .path("post")
                .path("security");
        assertThat(security.size()).isEqualTo(1);
        assertThat(security.path(0).has("accessToken")).isTrue();
        assertThat(security.path(0).has("csrf")).isTrue();

        assertThat(schema.path("components")
                        .path("securitySchemes")
                        .path("csrf")
                        .path("name")
                        .asText())
                .isEqualTo("X-CSRF-TOKEN");
    }

    @Test
    void memberIdentityCanExistWithoutAnEmailPasswordCredential() {
        String email = email();
        var member = new Member(UUID.randomUUID().toString(), email, "테스트 회원", false, java.time.Instant.now());
        var saved = members.saveAndFlush(member);
        assertThat(credentials.findById(saved.id())).isEmpty();
        assertThat(credentials.findCredentialByEmail(email)).isEmpty();
    }

    @Test
    void refreshRotatesCookieAndReplayRevokesEvenTheNewAccessToken() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        post("/email-verifications/confirm", Map.of("token", mailToken(email)));
        assertThat(login(email).statusCode()).isEqualTo(200);
        String previous = refreshCookie();
        refreshCsrf();
        assertThat(post("/refresh", Map.of()).statusCode()).isEqualTo(200);
        assertThat(refreshCookie()).isNotEqualTo(previous);
        String latestAccess = accessToken;
        assertThat(replayRefresh(previous).statusCode()).isEqualTo(401);
        assertThat(withToken("/api/v1/members/me", latestAccess).statusCode()).isEqualTo(401);
        refreshCsrf();
        assertThat(post("/refresh", Map.of()).statusCode()).isEqualTo(401);
    }

    @Test
    void idleAbsoluteExpiryAndLostStoreStateFailClosed() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        post("/email-verifications/confirm", Map.of("token", mailToken(email)));
        login(email);
        var redis = new org.springframework.data.redis.core.StringRedisTemplate(redisConnectionFactory);
        String key = grantKey(accessToken);
        redis.opsForHash().put(key, "idle", "1");
        assertThat(withToken("/api/v1/members/me", accessToken).statusCode()).isEqualTo(401);
        refreshCsrf();
        assertThat(post("/refresh", Map.of()).statusCode()).isEqualTo(401);
        refreshCsrf();
        login(email);
        key = grantKey(accessToken);
        redis.opsForHash().put(key, "absolute", "1");
        assertThat(withToken("/api/v1/members/me", accessToken).statusCode()).isEqualTo(401);
        refreshCsrf();
        assertThat(post("/refresh", Map.of()).statusCode()).isEqualTo(401);
        refreshCsrf();
        login(email);
        redis.delete(grantKey(accessToken));
        assertThat(withToken("/api/v1/members/me", accessToken).statusCode()).isEqualTo(401);
    }

    @Test
    void logoutAllRevokesPreviouslyIssuedAccessTokens() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        post("/email-verifications/confirm", Map.of("token", mailToken(email)));
        login(email);
        String first = accessToken;
        String second = loginOtherBrowser(email);
        assertThat(withToken("/api/v1/members/me", first).statusCode()).isEqualTo(200);
        refreshCsrf();
        assertThat(post("/logout-all", Map.of()).statusCode()).isEqualTo(204);
        assertThat(withToken("/api/v1/members/me", first).statusCode()).isEqualTo(401);
        assertThat(withToken("/api/v1/members/me", second).statusCode()).isEqualTo(401);
    }

    private String grantKey(String token) {
        var payload = mapper.readTree(
                new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8));
        return tokenStore.familyKey(
                payload.path("sub").asText(), payload.path("sid").asText());
    }

    private HttpResponse<String> replayRefresh(String previous) throws Exception {
        var jar = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        var refresh = new HttpCookie("IMHEAR_REFRESH", previous);
        refresh.setPath("/");
        refresh.setVersion(0);
        jar.getCookieStore().add(uri("/"), refresh);
        var other = HttpClient.newBuilder().cookieHandler(jar).build();
        var proof = other.send(
                HttpRequest.newBuilder(uri("/api/v1/auth/csrf")).GET().build(), HttpResponse.BodyHandlers.ofString());
        return other.send(
                HttpRequest.newBuilder(uri("/api/v1/auth/refresh"))
                        .header("X-CSRF-TOKEN", json(proof).path("token").asText())
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void reloginRevokesThePreviousBrowserGrant() throws Exception {
        String email = email();
        post("/register", registration(email, false));
        post("/email-verifications/confirm", Map.of("token", mailToken(email)));
        login(email);
        String previous = accessToken;
        refreshCsrf();
        login(email);
        assertThat(withToken("/api/v1/members/me", previous).statusCode()).isEqualTo(401);
        assertThat(get("/api/v1/members/me").statusCode()).isEqualTo(200);
    }

    private String loginOtherBrowser(String email) throws Exception {
        var jar = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        var other = HttpClient.newBuilder().cookieHandler(jar).build();
        var proof = other.send(
                HttpRequest.newBuilder(uri("/api/v1/auth/csrf")).GET().build(), HttpResponse.BodyHandlers.ofString());
        var signedIn = other.send(
                HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                        .header("Content-Type", "application/json")
                        .header("X-CSRF-TOKEN", json(proof).path("token").asText())
                        .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(
                                Map.of("email", email, "password", "a sufficiently long password"))))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(signedIn.statusCode()).isEqualTo(200);
        return json(signedIn).path("accessToken").asText();
    }

    private static String email() {
        return UUID.randomUUID() + "@example.test";
    }

    private static Map<String, Object> registration(String email, boolean consent) {
        var input = new HashMap<String, Object>();
        input.put("email", email);
        input.put("password", "a sufficiently long password");
        input.put("displayName", "테스트");
        input.put("termsAccepted", true);
        input.put("privacyAccepted", true);
        input.put("investmentProfileConsent", consent);
        return input;
    }

    private HttpResponse<String> login(String email) throws Exception {
        return post("/login", Map.of("email", email, "password", "a sufficiently long password"));
    }

    private void refreshCsrf() throws Exception {
        csrf = json(get("/api/v1/auth/csrf")).path("token").asText();
    }

    private String refreshCookie() {
        return cookies.getCookieStore().getCookies().stream()
                .filter(cookie -> cookie.getName().equals("IMHEAR_REFRESH"))
                .findFirst()
                .orElseThrow()
                .getValue();
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return withToken(path, accessToken);
    }

    private HttpResponse<String> withToken(String path, String token) throws Exception {
        var builder = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> post(String path, Object body) throws Exception {
        if (path.equals("/email-verifications/confirm") && body instanceof Map<?, ?> values) {
            var confirmed = new HashMap<String, Object>();
            values.forEach((key, value) -> confirmed.put(key.toString(), value));
            confirmed.putIfAbsent("password", "a sufficiently long password");
            body = confirmed;
        }
        var builder = HttpRequest.newBuilder(uri("/api/v1/auth" + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", csrf);
        if (path.equals("/logout-all") && accessToken != null) {
            builder.header("Authorization", "Bearer " + accessToken);
        }
        var response = client.send(
                builder.POST(HttpRequest.BodyPublishers.ofString(
                                mapper.writeValueAsString(body), StandardCharsets.UTF_8))
                        .build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if ((path.equals("/login") || path.equals("/refresh")) && response.statusCode() == 200) {
            accessToken = json(response).path("accessToken").asText();
        }
        return response;
    }

    private JsonNode json(HttpResponse<String> response) {
        return mapper.readTree(response.body());
    }

    private String mailToken(String email) throws Exception {
        String origin = env("MEMBER_TEST_MAIL_URL", "http://127.0.0.1:18035");
        var mailbox = HttpClient.newHttpClient();
        var messages = mapper.readTree(mailbox.send(
                                HttpRequest.newBuilder(URI.create(origin + "/api/v1/messages"))
                                        .GET()
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body())
                .path("messages");
        for (var message : messages) {
            if (email.equals(message.path("To").path(0).path("Address").asText())) {
                var detail = mapper.readTree(mailbox.send(
                                HttpRequest.newBuilder(URI.create(origin + "/api/v1/message/"
                                                + message.path("ID").asText()))
                                        .GET()
                                        .build(),
                                HttpResponse.BodyHandlers.ofString())
                        .body());
                var match = Pattern.compile("(?m)^[A-Za-z0-9_-]{43}$")
                        .matcher(detail.path("Text").asText());
                if (match.find()) {
                    return match.group();
                }
            }
        }
        throw new AssertionError("Verification email not delivered");
    }
}
