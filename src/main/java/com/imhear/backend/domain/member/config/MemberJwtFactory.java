package com.imhear.backend.domain.member.config;

import com.imhear.backend.domain.member.domain.RefreshHandle;
import com.nimbusds.jose.*;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.*;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.*;
import java.util.Set;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;

public final class MemberJwtFactory {
    private MemberJwtFactory() {}

    public static JwtEncoder encoder(MemberJwtKeys keys) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new com.nimbusds.jose.jwk.JWKSet(keys.signing())));
    }

    public static JwtDecoder decoder(MemberJwtKeys keys, MemberTokenSettings settings, Clock clock) {
        var processor = new DefaultJWTProcessor<SecurityContext>();
        // 필수 클레임·시각 검증은 아래 Spring validator와 주입 Clock으로 일원화한다.
        processor.setJWTClaimsSetVerifier((claims, context) -> {});
        processor.setJWSTypeVerifier(new DefaultJOSEObjectTypeVerifier<>(new JOSEObjectType("at+jwt")));
        processor.setJWSKeySelector(
                new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, new ImmutableJWKSet<>(keys.verification())));
        var decoder = new NimbusJwtDecoder(processor);
        var timestamps = new JwtTimestampValidator(Duration.ZERO);
        timestamps.setClock(clock);
        Set<String> kids = keys.verification().getKeys().stream()
                .map(key -> key.getKeyID())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        OAuth2TokenValidator<Jwt> required = jwt -> {
            try {
                Instant issued = jwt.getIssuedAt(), expires = jwt.getExpiresAt(), notBefore = jwt.getNotBefore();
                boolean valid = RefreshHandle.uuid(jwt.getSubject())
                        && RefreshHandle.uuid(jwt.getClaimAsString("sid"))
                        && RefreshHandle.uuid(jwt.getId())
                        && jwt.getAudience() != null
                        && jwt.getAudience().equals(java.util.List.of(settings.audience()))
                        && issued != null
                        && expires != null
                        && notBefore != null
                        && notBefore.equals(issued)
                        && !issued.isAfter(clock.instant())
                        && expires.isAfter(issued)
                        && !expires.isAfter(issued.plus(settings.accessTtl()))
                        && "at+jwt".equals(jwt.getHeaders().get("typ"))
                        && kids.contains(jwt.getHeaders().get("kid"));
                return valid ? OAuth2TokenValidatorResult.success() : invalid();
            } catch (RuntimeException error) {
                return invalid();
            }
        };
        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(required, timestamps, new JwtIssuerValidator(settings.issuer())));
        return decoder;
    }

    private static OAuth2TokenValidatorResult invalid() {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid access token", null));
    }
}
