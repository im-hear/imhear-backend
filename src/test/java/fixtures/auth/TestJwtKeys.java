package fixtures.auth;

import com.imhear.backend.domain.member.config.*;
import com.nimbusds.jose.*;
import com.nimbusds.jose.jwk.*;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.*;

public final class TestJwtKeys {
    private static final Path DIRECTORY;
    private static final RSAKey ACTIVE;

    static {
        try {
            DIRECTORY = Files.createTempDirectory("imhear-jwt-tests-");
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(3072);
            var pair = generator.generateKeyPair();
            ACTIVE = new RSAKey.Builder((RSAPublicKey) pair.getPublic())
                    .privateKey((RSAPrivateKey) pair.getPrivate())
                    .keyID("test-active")
                    .algorithm(JWSAlgorithm.RS256)
                    .keyUse(KeyUse.SIGNATURE)
                    .build();
            Files.writeString(
                    DIRECTORY.resolve("private.pem"),
                    "-----BEGIN PRIVATE KEY-----\n"
                            + Base64.getMimeEncoder(64, new byte[] {10})
                                    .encodeToString(pair.getPrivate().getEncoded())
                            + "\n-----END PRIVATE KEY-----\n");
            Files.writeString(DIRECTORY.resolve("public.json"), new JWKSet(ACTIVE.toPublicJWK()).toString());
        } catch (Exception error) {
            throw new ExceptionInInitializerError("Test key setup failed");
        }
    }

    private TestJwtKeys() {}

    public static MemberTokenSettings settings() {
        return new MemberTokenSettings(
                "https://api.imhear.test",
                "imhear-api",
                "test-active",
                DIRECTORY.resolve("private.pem").toString(),
                DIRECTORY.resolve("public.json").toString(),
                Duration.ofMinutes(5),
                Duration.ofMinutes(30),
                Duration.ofHours(8),
                10,
                "imhear:jwt:test");
    }

    public static MemberJwtKeys keys() {
        return MemberJwtKeys.load(settings());
    }
}
