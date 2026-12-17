package com.imhear.backend.domain.member;

import static org.assertj.core.api.Assertions.*;

import com.imhear.backend.domain.member.config.PasskeySettings;
import com.imhear.backend.domain.member.repository.PasskeyVerifier;
import com.imhear.backend.domain.member.service.VerificationTokens;
import com.imhear.backend.global.error.BusinessException;
import fixtures.auth.PasskeyDevice;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PasskeyVerifierTests {
    private final String origin = "http://localhost:5173";
    private final PasskeyVerifier verifier =
            new PasskeyVerifier(new PasskeySettings("localhost", origin, origin, "test"));

    @Test
    void verifiesRealSignatureAndStoredCredentialRoundTrip() throws Exception {
        var device = new PasskeyDevice();
        String challenge = VerificationTokens.create();
        var credential = verifier.register(device.registration(challenge, origin, true), challenge);
        String member = UUID.randomUUID().toString(), assertion = VerificationTokens.create();
        String saved = verifier.authenticate(
                device.assertion(assertion, origin, member, 1, true), assertion, credential.record(), member);
        assertThat(saved).isNotBlank().doesNotContain("privateKey");
        assertThat(verifier.credentialId(device.assertion(assertion, origin, member, 2, true)))
                .isEqualTo(credential.id());
    }

    @Test
    void rejectsWrongOriginChallengeAndMissingUserVerificationAtRegistration() throws Exception {
        var device = new PasskeyDevice();
        String challenge = VerificationTokens.create();
        for (String response : java.util.List.of(
                device.registration(challenge, "https://evil.example", true),
                device.registration(VerificationTokens.create(), origin, true),
                device.registration(challenge, origin, false))) {
            assertThatThrownBy(() -> verifier.register(response, challenge)).isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void rejectsForgedUserHandleMissingUvAndCounterReplay() throws Exception {
        var device = new PasskeyDevice();
        String challenge = VerificationTokens.create(),
                member = UUID.randomUUID().toString();
        var credential = verifier.register(device.registration(challenge, origin, true), challenge);
        String next = VerificationTokens.create();
        String saved = verifier.authenticate(
                device.assertion(next, origin, member, 1, true), next, credential.record(), member);
        for (String response : java.util.List.of(
                device.assertion(next, origin, UUID.randomUUID().toString(), 2, true),
                device.assertion(next, origin, member, 2, false),
                device.assertion(next, origin, member, 1, true))) {
            assertThatThrownBy(() -> verifier.authenticate(response, next, saved, member))
                    .isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void restrictsRpAndOriginConfiguration() {
        assertThatThrownBy(
                        () -> new PasskeySettings("localhost", "https://evil.example", "https://evil.example", "test"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PasskeySettings("example.com", "http://example.com", "http://example.com", "test"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
