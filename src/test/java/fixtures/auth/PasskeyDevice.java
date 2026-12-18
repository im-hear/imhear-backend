package fixtures.auth;

import com.webauthn4j.converter.AuthenticatorDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.attestation.AttestationObject;
import com.webauthn4j.data.attestation.authenticator.*;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.extension.authenticator.RegistrationExtensionAuthenticatorOutput;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.*;

/** 테스트 전용 인증기. 공개키만 서버에 보내며 assertion은 실제 EC 개인키로 서명한다. */
public class PasskeyDevice {
    private final KeyPair keys;
    private final byte[] id = new byte[32];
    private final ObjectConverter json = new ObjectConverter();

    public PasskeyDevice() throws Exception {
        var generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        keys = generator.generateKeyPair();
        new SecureRandom().nextBytes(id);
    }

    public String registration(String challenge, String origin, boolean uv) throws Exception {
        var publicKey = EC2COSEKey.create(
                (ECPublicKey) keys.getPublic(),
                com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier.ES256);
        var data = new AuthenticatorData<RegistrationExtensionAuthenticatorOutput>(
                hash("localhost".getBytes(StandardCharsets.UTF_8)),
                (byte) (uv ? 0x45 : 0x41),
                0,
                new AttestedCredentialData(AAGUID.ZERO, id, publicKey));
        var attestation = new AttestationObject(data, new NoneAttestationStatement());
        return json.getJsonConverter()
                .writeValueAsString(Map.of(
                        "id",
                        encode(id),
                        "rawId",
                        encode(id),
                        "type",
                        "public-key",
                        "response",
                        Map.of(
                                "attestationObject",
                                encode(new com.webauthn4j.converter.AttestationObjectConverter(json)
                                        .convertToBytes(attestation)),
                                "clientDataJSON",
                                encode(clientData("webauthn.create", challenge, origin)),
                                "transports",
                                List.of("internal")),
                        "clientExtensionResults",
                        Map.of("credProps", Map.of("rk", true))));
    }

    public String assertion(String challenge, String origin, String memberId, long counter, boolean uv)
            throws Exception {
        var data = new AuthenticatorData<>(
                hash("localhost".getBytes(StandardCharsets.UTF_8)), (byte) (uv ? 5 : 1), counter);
        byte[] authenticator = new AuthenticatorDataConverter(json).convert(data);
        byte[] client = clientData("webauthn.get", challenge, origin);
        var signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(keys.getPrivate());
        signature.update(authenticator);
        signature.update(hash(client));
        return json.getJsonConverter()
                .writeValueAsString(Map.of(
                        "id",
                        encode(id),
                        "rawId",
                        encode(id),
                        "type",
                        "public-key",
                        "response",
                        Map.of(
                                "authenticatorData",
                                encode(authenticator),
                                "clientDataJSON",
                                encode(client),
                                "signature",
                                encode(signature.sign()),
                                "userHandle",
                                encode(memberId.getBytes(StandardCharsets.UTF_8))),
                        "clientExtensionResults",
                        Map.of()));
    }

    private byte[] clientData(String type, String challenge, String origin) {
        return json.getJsonConverter()
                .writeValueAsBytes(
                        Map.of("type", type, "challenge", challenge, "origin", origin, "crossOrigin", false));
    }

    private static byte[] hash(byte[] value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value);
    }

    private static String encode(byte[] value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(value);
    }
}
