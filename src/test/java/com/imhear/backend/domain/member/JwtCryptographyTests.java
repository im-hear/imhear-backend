package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.member.config.*;
import com.imhear.backend.domain.member.domain.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.jwk.*;
import fixtures.auth.TestJwtKeys;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

class JwtCryptographyTests {
    private final Instant now = Instant.parse("2026-12-17T00:00:00Z");
    private final MemberTokenSettings settings = TestJwtKeys.settings();
    private final MemberJwtKeys keys = TestJwtKeys.keys();
    private final JwtEncoder encoder = MemberJwtFactory.encoder(keys);
    private final JwtDecoder decoder = MemberJwtFactory.decoder(keys, settings, Clock.fixed(now, ZoneOffset.UTC));

    private JwtClaimsSet.Builder claims() {
        return JwtClaimsSet.builder()
                .issuer(settings.issuer())
                .subject(UUID.randomUUID().toString())
                .audience(List.of(settings.audience()))
                .issuedAt(now)
                .notBefore(now)
                .expiresAt(now.plusSeconds(300))
                .id(UUID.randomUUID().toString())
                .claim("sid", UUID.randomUUID().toString());
    }

    private String sign(JwtClaimsSet claims, String type) {
        return encoder.encode(JwtEncoderParameters.from(
                        JwsHeader.with(SignatureAlgorithm.RS256)
                                .keyId(settings.keyId())
                                .type(type)
                                .build(),
                        claims))
                .getTokenValue();
    }

    @Test
    void validAccessTokenRequiresAllExpectedClaims() {
        var jwt = decoder.decode(sign(claims().build(), "at+jwt"));
        assertThat(jwt.getSubject()).isNotBlank();
        assertThat(jwt.getHeaders().get("alg")).isEqualTo("RS256");
    }

    @Test
    void wrongIssuerAudienceSubjectAndTokenTypeAreRejected() {
        for (var invalid : List.of(
                claims().issuer("https://attacker.invalid").build(),
                claims().audience(List.of("another-api")).build(),
                claims().subject("not-a-member").build(),
                claims().claims(values -> values.remove("sid")).build(),
                claims().id("not-a-jti").build())) {
            assertThatThrownBy(() -> decoder.decode(sign(invalid, "at+jwt"))).isInstanceOf(JwtException.class);
        }
        assertThatThrownBy(() -> decoder.decode(sign(claims().build(), "JWT"))).isInstanceOf(JwtException.class);
    }

    @Test
    void expiryFutureIssueAndExtendedLifetimeAreRejected() {
        for (var invalid : List.of(
                claims().issuedAt(now.minusSeconds(301))
                        .notBefore(now.minusSeconds(301))
                        .expiresAt(now.minusSeconds(1))
                        .build(),
                claims().issuedAt(now.plusSeconds(1))
                        .notBefore(now.plusSeconds(1))
                        .expiresAt(now.plusSeconds(301))
                        .build(),
                claims().expiresAt(now.plusSeconds(301)).build())) {
            assertThatThrownBy(() -> decoder.decode(sign(invalid, "at+jwt"))).isInstanceOf(JwtException.class);
        }
    }

    @Test
    void tamperingAndUnsignedTokensCannotBecomeAuthentication() {
        String token = sign(claims().build(), "at+jwt");
        String[] pieces = token.split("\\.");
        String badSignature =
                pieces[0] + "." + pieces[1] + "." + (pieces[2].charAt(0) == 'A' ? "B" : "A") + pieces[2].substring(1);
        assertThatThrownBy(() -> decoder.decode(badSignature)).isInstanceOf(JwtException.class);
        String none = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes()) + "."
                + pieces[1] + ".";
        assertThatThrownBy(() -> decoder.decode(none)).isInstanceOf(JwtException.class);
    }

    @Test
    void retainedVerificationKeysAllowControlledRotation() throws Exception {
        var generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(3072);
        var pair = generator.generateKeyPair();
        var next = new RSAKey.Builder((java.security.interfaces.RSAPublicKey) pair.getPublic())
                .privateKey((java.security.interfaces.RSAPrivateKey) pair.getPrivate())
                .keyID("next")
                .algorithm(JWSAlgorithm.RS256)
                .keyUse(KeyUse.SIGNATURE)
                .build();
        var rotated = new MemberJwtKeys(next, new JWKSet(List.of(keys.signing().toPublicJWK(), next.toPublicJWK())));
        var rotatedDecoder = MemberJwtFactory.decoder(rotated, settings, Clock.fixed(now, ZoneOffset.UTC));
        assertThat(rotatedDecoder.decode(sign(claims().build(), "at+jwt")).getSubject())
                .isNotEmpty();
        var retiredDecoder = MemberJwtFactory.decoder(
                new MemberJwtKeys(next, new JWKSet(next.toPublicJWK())), settings, Clock.fixed(now, ZoneOffset.UTC));
        assertThatThrownBy(() -> retiredDecoder.decode(sign(claims().build(), "at+jwt")))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void unsafeLifetimePoliciesAndMalformedRefreshTokensAreRejected() {
        assertThatThrownBy(() ->
                        new TokenTtlPolicy(Duration.ofMinutes(16), Duration.ofMinutes(30), Duration.ofHours(8), 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RefreshHandle.parse("not-a-refresh-token"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(keys.toString()).isEqualTo("MemberJwtKeys[redacted]");
    }

    @Test
    void missingRequiredClaimsAreRejectedEvenWithAValidSignature() {
        for (String field : List.of("exp", "iat", "nbf", "sub", "sid", "jti", "iss", "aud")) {
            var invalid = claims().claims(values -> values.remove(field)).build();
            assertThatThrownBy(() -> decoder.decode(sign(invalid, "at+jwt"))).isInstanceOf(JwtException.class);
        }
    }

    @Test
    void publicRsaKeyCannotBeUsedAsAHmacSigningSecret() throws Exception {
        var valid = com.nimbusds.jwt.SignedJWT.parse(sign(claims().build(), "at+jwt"));
        var confused = new com.nimbusds.jwt.SignedJWT(
                new com.nimbusds.jose.JWSHeader.Builder(JWSAlgorithm.HS256)
                        .keyID(settings.keyId())
                        .type(new com.nimbusds.jose.JOSEObjectType("at+jwt"))
                        .build(),
                valid.getJWTClaimsSet());
        confused.sign(new com.nimbusds.jose.crypto.MACSigner(
                keys.signing().toRSAPublicKey().getEncoded()));
        assertThatThrownBy(() -> decoder.decode(confused.serialize())).isInstanceOf(JwtException.class);
    }

    @Test
    void invalidKeyConfigurationDoesNotLeakKeyMaterialInItsFailure() throws Exception {
        var directory = java.nio.file.Files.createTempDirectory("imhear-invalid-key-");
        var path = directory.resolve("public.json");
        java.nio.file.Files.writeString(path, "private-marker-not-a-real-key");
        var invalid = new MemberTokenSettings(
                settings.issuer(),
                settings.audience(),
                settings.keyId(),
                settings.privateKeyFile(),
                path.toString(),
                settings.accessTtl(),
                settings.refreshIdleTtl(),
                settings.absoluteTtl(),
                settings.maxSessions(),
                settings.namespace());
        assertThatThrownBy(() -> MemberJwtKeys.load(invalid))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Invalid member JWT key configuration")
                .hasNoCause();
    }
}
