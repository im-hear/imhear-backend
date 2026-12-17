package com.imhear.backend.domain.member.config;

import com.nimbusds.jose.*;
import com.nimbusds.jose.jwk.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;

public record MemberJwtKeys(RSAKey signing, JWKSet verification) {
    public static MemberJwtKeys load(MemberTokenSettings settings) {
        try {
            var publicKeys = JWKSet.parse(read(settings.publicJwksFile(), 65536));
            if (publicKeys.getKeys().isEmpty() || publicKeys.getKeys().size() > 8) {
                throw invalid();
            }
            var ids = new HashSet<String>();
            for (var key : publicKeys.getKeys()) {
                if (!(key instanceof RSAKey rsa)
                        || key.isPrivate()
                        || !JWSAlgorithm.RS256.equals(key.getAlgorithm())
                        || !KeyUse.SIGNATURE.equals(key.getKeyUse())
                        || key.getKeyID() == null
                        || !key.getKeyID().matches("[A-Za-z0-9_-]{1,64}")
                        || !ids.add(key.getKeyID())
                        || rsa.toRSAPublicKey().getModulus().bitLength() < 3072
                        || rsa.toRSAPublicKey().getModulus().bitLength() > 8192) {
                    throw invalid();
                }
            }
            var active = publicKeys.getKeyByKeyId(settings.keyId());
            if (!(active instanceof RSAKey rsa)) {
                throw invalid();
            }
            String pem = read(settings.privateKeyFile(), 16384);
            if (!pem.startsWith("-----BEGIN PRIVATE KEY-----") || !pem.contains("-----END PRIVATE KEY-----")) {
                throw invalid();
            }
            byte[] bytes = Base64.getMimeDecoder()
                    .decode(pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", ""));
            var privateKey =
                    (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(bytes));
            var signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey);
            signature.update("imhear-key-check".getBytes(StandardCharsets.UTF_8));
            byte[] signed = signature.sign();
            signature.initVerify(rsa.toRSAPublicKey());
            signature.update("imhear-key-check".getBytes(StandardCharsets.UTF_8));
            if (!signature.verify(signed)) {
                throw invalid();
            }
            return new MemberJwtKeys(
                    new RSAKey.Builder(rsa.toRSAPublicKey())
                            .privateKey(privateKey)
                            .keyID(settings.keyId())
                            .algorithm(JWSAlgorithm.RS256)
                            .keyUse(KeyUse.SIGNATURE)
                            .build(),
                    publicKeys);
        } catch (Exception error) {
            // 파서 예외는 PEM/JWK 원문을 담을 수 있어 기동 오류에도 첨부하지 않는다.
            throw invalid();
        }
    }

    private static String read(String file, int limit) throws IOException {
        try (var input = Files.newInputStream(Path.of(file))) {
            byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length > limit) {
                throw invalid();
            }
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException("Invalid member JWT key configuration");
    }

    @Override
    public String toString() {
        return "MemberJwtKeys[redacted]";
    }
}
