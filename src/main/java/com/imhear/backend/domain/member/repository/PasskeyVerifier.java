package com.imhear.backend.domain.member.repository;

import com.imhear.backend.domain.member.config.PasskeySettings;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.global.error.BusinessException;
import com.webauthn4j.WebAuthnManager;
import com.webauthn4j.converter.AttestedCredentialDataConverter;
import com.webauthn4j.converter.exception.DataConversionException;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.credential.CredentialRecordImpl;
import com.webauthn4j.data.*;
import com.webauthn4j.data.attestation.statement.COSEAlgorithmIdentifier;
import com.webauthn4j.data.attestation.statement.NoneAttestationStatement;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.data.client.challenge.DefaultChallenge;
import com.webauthn4j.server.ServerProperty;
import com.webauthn4j.verifier.exception.VerificationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** WebAuthn4J에 서명·challenge·Origin·RP ID·UP/UV 검증을 위임한다. */
public class PasskeyVerifier {
    private final PasskeySettings settings;
    private final ObjectConverter converter = new ObjectConverter();
    // non-strict는 attestation 제조사 신뢰목록을 요구하지 않는다는 뜻이며 서명·Origin·UP/UV 검증은 유지한다.
    private final WebAuthnManager manager = WebAuthnManager.createNonStrictWebAuthnManager(converter);

    public PasskeyVerifier(PasskeySettings settings) {
        this.settings = settings;
    }

    public record VerifiedCredential(String id, String record) {
        @Override
        public String toString() {
            return "VerifiedCredential[redacted]";
        }
    }

    public VerifiedCredential register(String response, String challenge) {
        try {
            var parameters = new RegistrationParameters(
                    server(challenge),
                    List.of(new PublicKeyCredentialParameters(
                            PublicKeyCredentialType.PUBLIC_KEY, COSEAlgorithmIdentifier.ES256)),
                    true,
                    true);
            var data = manager.verifyRegistrationResponseJSON(response, parameters);
            var record = new CredentialRecordImpl(
                    data.getAttestationObject(),
                    data.getCollectedClientData(),
                    data.getClientExtensions(),
                    data.getTransports());
            String id = Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(record.getAttestedCredentialData().getCredentialId());
            return new VerifiedCredential(id, pack(record));
        } catch (DataConversionException | VerificationException | IllegalArgumentException error) {
            throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED, error);
        }
    }

    public String credentialId(String response) {
        try {
            return Base64.getUrlEncoder()
                    .withoutPadding()
                    .encodeToString(
                            manager.parseAuthenticationResponseJSON(response).getCredentialId());
        } catch (DataConversionException | IllegalArgumentException error) {
            throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED, error);
        }
    }

    public String authenticate(String response, String challenge, String stored, String memberId) {
        return authenticate(response, challenge, stored, memberId, true);
    }

    public String authenticate(
            String response, String challenge, String stored, String memberId, boolean discoverable) {
        // DB에 보관한 레코드의 역직렬화 오류는 사용자 인증 오류로 숨기지 않는다.
        var record = unpack(stored);
        try {
            var data = manager.verifyAuthenticationResponseJSON(
                    response, new AuthenticationParameters(server(challenge), record, null, true, true));
            if ((discoverable && data.getUserHandle() == null)
                    || (data.getUserHandle() != null
                            && !MessageDigest.isEqual(
                                    data.getUserHandle(), memberId.getBytes(StandardCharsets.UTF_8)))) {
                throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED);
            }
            record.setCounter(data.getAuthenticatorData().getSignCount());
            record.setUvInitialized(true);
            record.setBackedUp(data.getAuthenticatorData().isFlagBS());
            return pack(record);
        } catch (DataConversionException | VerificationException | IllegalArgumentException error) {
            throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED, error);
        }
    }

    // 라이브러리 구현 객체 자체가 아닌 버전 있는 공개키·검증 상태를 저장한다.
    public record StoredCredential(
            int version,
            String attestedData,
            long counter,
            boolean uvInitialized,
            boolean backupEligible,
            boolean backedUp) {}

    private String pack(CredentialRecordImpl record) {
        var data = new AttestedCredentialDataConverter(converter).convert(record.getAttestedCredentialData());
        return converter
                .getJsonMapper()
                .writeValueAsString(new StoredCredential(
                        1,
                        Base64.getUrlEncoder().withoutPadding().encodeToString(data),
                        record.getCounter(),
                        Boolean.TRUE.equals(record.isUvInitialized()),
                        Boolean.TRUE.equals(record.isBackupEligible()),
                        Boolean.TRUE.equals(record.isBackedUp())));
    }

    private CredentialRecordImpl unpack(String value) {
        var stored = converter.getJsonMapper().readValue(value, StoredCredential.class);
        if (stored.version() != 1 || stored.counter() < 0 || stored.counter() > 0xffffffffL)
            throw new IllegalStateException("Unsupported stored passkey record");
        var attested = new AttestedCredentialDataConverter(converter)
                .convert(Base64.getUrlDecoder().decode(stored.attestedData()));
        return new CredentialRecordImpl(
                new NoneAttestationStatement(),
                stored.uvInitialized(),
                stored.backupEligible(),
                stored.backedUp(),
                stored.counter(),
                attested,
                null,
                null,
                null,
                Set.of());
    }

    private ServerProperty server(String challenge) {
        return ServerProperty.builder()
                .origin(new Origin(settings.origin()))
                .rpId(settings.rpId())
                .challenge(new DefaultChallenge(Base64.getUrlDecoder().decode(challenge)))
                .build();
    }
}
