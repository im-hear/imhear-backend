package com.imhear.backend.domain.notification.service;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "member.enabled", havingValue = "true")
public class WebPush {
    private final String publicKey;
    private final String subject;
    private final ECKey key;
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    public WebPush(
            @Value("${NOTIFICATION_VAPID_PUBLIC_KEY:}") String pub,
            @Value("${NOTIFICATION_VAPID_PRIVATE_KEY:}") String priv,
            @Value("${NOTIFICATION_VAPID_SUBJECT:}") String contact) {
        if (pub.isBlank() && priv.isBlank() && contact.isBlank()) {
            publicKey = null;
            subject = null;
            key = null;
            return;
        }
        try {
            URI uri = URI.create(contact);
            byte[] point = Base64.getUrlDecoder().decode(pub);
            if (point.length != 65
                    || point[0] != 4
                    || Base64.getUrlDecoder().decode(priv).length != 32
                    || !("mailto".equals(uri.getScheme()) || "https".equals(uri.getScheme()) && uri.getHost() != null))
                throw new IllegalArgumentException();
            key = new ECKey.Builder(
                            Curve.P_256,
                            Base64URL.encode(Arrays.copyOfRange(point, 1, 33)),
                            Base64URL.encode(Arrays.copyOfRange(point, 33, 65)))
                    .d(new Base64URL(priv))
                    .build();
            publicKey = pub;
            subject = contact;
            var signed = token("https://example.org");
            if (!signed.verify(new com.nimbusds.jose.crypto.ECDSAVerifier(key.toPublicJWK())))
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException | JOSEException e) {
            throw new IllegalStateException("Invalid Web Push configuration");
        }
    }

    public String publicKey() {
        return publicKey;
    }

    public static boolean allowed(String endpoint) {
        if (endpoint == null || endpoint.length() > 2048) return false;
        try {
            var uri = URI.create(endpoint);
            var host = uri.getHost();
            if (host == null
                    || !"https".equals(uri.getScheme())
                    || !host.equals(uri.getRawAuthority())
                    || uri.getRawFragment() != null
                    || !uri.toASCIIString().equals(endpoint)) return false;
            if (host.matches("[a-z0-9-]+[.]notify[.]windows[.]com"))
                return "/w/".equals(uri.getRawPath())
                        && uri.getRawQuery() != null
                        && uri.getRawQuery().matches("token=[A-Za-z0-9%_+./=-]{16,1800}");
            if (uri.getRawQuery() != null) return false;
            return switch (host) {
                case "fcm.googleapis.com" -> uri.getRawPath().matches("/fcm/send/[A-Za-z0-9:_-]{16,1800}");
                case "updates.push.services.mozilla.com" -> uri.getRawPath()
                        .matches("/wpush/v[12]/[A-Za-z0-9_=-]{16,1800}");
                case "web.push.apple.com" -> uri.getRawPath().matches("/[A-Za-z0-9_-]{16,1800}");
                default -> false;
            };
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    SignedJWT token(String origin) throws JOSEException {
        var claims = new JWTClaimsSet.Builder()
                .audience(origin)
                .subject(subject)
                .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                .build();
        var jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.ES256)
                        .type(JOSEObjectType.JWT)
                        .build(),
                claims);
        jwt.sign(new ECDSASigner(key));
        return jwt;
    }

    int send(String endpoint) throws JOSEException, java.io.IOException, InterruptedException {
        if (!allowed(endpoint) || key == null) return 410;
        var uri = URI.create(endpoint);
        var jwt = token("https://" + uri.getHost());
        var request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(5))
                .header("TTL", "300")
                .header("Authorization", "vapid t=" + jwt.serialize() + ", k=" + publicKey)
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
