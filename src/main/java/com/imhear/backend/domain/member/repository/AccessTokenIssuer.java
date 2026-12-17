package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.domain.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

public class AccessTokenIssuer {
    private final JwtEncoder encoder;
    private final Clock clock;
    private final TokenTtlPolicy policy;
    private final String issuer, audience, keyId;

    public AccessTokenIssuer(
            JwtEncoder encoder, Clock clock, TokenTtlPolicy policy, String issuer, String audience, String keyId) {
        this.encoder = encoder;
        this.clock = clock;
        this.policy = policy;
        this.issuer = issuer;
        this.audience = audience;
        this.keyId = keyId;
    }

    public AccessJwt issue(String memberId, String sessionId, Instant absoluteExpiry) {
        Instant issued = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiry = issued.plus(policy.access());
        if (expiry.isAfter(absoluteExpiry)) {
            expiry = absoluteExpiry;
        }
        if (!expiry.isAfter(issued)) {
            throw new IllegalStateException("Grant already expired");
        }
        var claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(memberId)
                .audience(List.of(audience))
                .issuedAt(issued)
                .notBefore(issued)
                .expiresAt(expiry)
                .id(UUID.randomUUID().toString())
                .claim("sid", sessionId)
                .build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256)
                .keyId(keyId)
                .type("at+jwt")
                .build();
        return new AccessJwt(
                encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue(), issued, expiry);
    }
}
