package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.member.repository.*;
import fixtures.auth.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.*;
import tools.jackson.databind.*;

@EnabledIfEnvironmentVariable(named = "MEMBER_INTEGRATION", matches = "true")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "member.enabled=true",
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
    MemberRepository members;

    @Autowired
    RecoveryCodeRepository codes;

    @Autowired
    org.springframework.data.redis.connection.RedisConnectionFactory redisFactory;

    private HttpClient client;
    private String access;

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
    void unknownRecoveryEmailHasTheSameConfirmationFlowWithoutCreatingAnAccount() throws Exception {
        String email = email();
        mail(email, "RECOVER");
        confirm(email);
        assertThat(post("/api/v1/auth/passkeys/recover/options", Map.of("recoveryCode", "0".repeat(32)))
                        .statusCode())
                .isEqualTo(400);
        assertThat(members.findByEmail(email)).isEmpty();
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
        assertThat(post("/api/v1/auth/passkeys/email/confirm", Map.of("token", mailToken(email)))
                        .statusCode())
                .isEqualTo(200);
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
        String csrf = body(get("/api/v1/auth/csrf", null)).path("token").asText();
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-CSRF-TOKEN", csrf);
        if (path.startsWith("/api/v1/members/") && access != null) builder.header("Authorization", "Bearer " + access);
        return client.send(
                builder.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(value)))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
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
