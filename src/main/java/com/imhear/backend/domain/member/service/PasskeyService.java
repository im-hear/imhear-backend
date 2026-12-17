package com.imhear.backend.domain.member.service;

import static com.imhear.backend.domain.member.domain.PasskeyState.Kind.*;

import com.imhear.backend.domain.member.config.PasskeySettings;
import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.global.error.BusinessException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

public class PasskeyService {
    private final PasskeyStateStore states;
    private final PasskeyAccountService accounts;
    private final PasskeyVerifier verifier;
    private final PasskeyMailSender mail;
    private final AuthRateLimiter limits;
    private final PasskeySettings settings;

    public PasskeyService(
            PasskeyStateStore states,
            PasskeyAccountService accounts,
            PasskeyVerifier verifier,
            PasskeyMailSender mail,
            AuthRateLimiter limits,
            PasskeySettings settings) {
        this.states = states;
        this.accounts = accounts;
        this.verifier = verifier;
        this.mail = mail;
        this.limits = limits;
        this.settings = settings;
    }

    public void email(String input, PasskeyRequests.Purpose purpose, String address) {
        String email;
        try {
            email = EmailAddress.normalize(input);
        } catch (IllegalArgumentException error) {
            throw new BusinessException(MemberError.MEMBER_INPUT_INVALID, error);
        }
        boolean recovery = purpose != PasskeyRequests.Purpose.SIGNUP;
        limits.check(recovery ? "recovery-mail" : "signup-mail", address, email);
        // 가입 여부에 따른 응답·메일 전송 시간 차이를 만들지 않는다. 복구 권한은 두 증거로 별도 확인한다.
        String secret = VerificationTokens.create();
        var message = new PasskeyState(
                purpose == PasskeyRequests.Purpose.PASSWORD_RESET
                        ? MAIL_PASSWORD_RESET
                        : recovery ? MAIL_RECOVER : MAIL_SIGNUP,
                email,
                "",
                "",
                "",
                "",
                false,
                "");
        states.mail(secret, message);
        mail.confirmation(email, secret, message.kind());
    }

    public record Confirmation(String cookie, PasskeyResponses.Flow flow) {
        @Override
        public String toString() {
            return "Confirmation[redacted]";
        }
    }

    public Confirmation confirm(String token, String address) {
        limits.check("verify", address, null);
        var email = states.consumeMail(token);
        String secret = VerificationTokens.create();
        String memberId = accounts.byEmail(email.email()).map(Member::id).orElseGet(() -> UUID.randomUUID()
                .toString());
        var flow = new PasskeyState(
                email.kind() == MAIL_PASSWORD_RESET
                        ? FLOW_PASSWORD_RESET
                        : email.kind() == MAIL_RECOVER ? FLOW_RECOVER : FLOW_SIGNUP,
                email.email(),
                memberId,
                VerificationTokens.create(),
                "",
                "",
                false,
                "");
        states.put("flow", secret, flow, Duration.ofMinutes(10));
        return new Confirmation(secret, flowResponse(flow));
    }

    public PasskeyResponses.Flow flow(String secret) {
        var state = states.read("flow", secret);
        return flowResponse(state);
    }

    private PasskeyResponses.Flow flowResponse(PasskeyState state) {
        // Previously issued flows have no target identifier and must be verified again.
        if (state.binding() == null || !state.binding().matches("[A-Za-z0-9_-]{43}")) {
            throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        }
        return new PasskeyResponses.Flow(
                state.kind() == FLOW_PASSWORD_RESET
                        ? "PASSWORD_RESET"
                        : state.kind() == FLOW_RECOVER ? "RECOVER" : "SIGNUP",
                state.email(),
                state.kind() == FLOW_SIGNUP
                        && accounts.byEmail(state.email())
                                .filter(member -> member.status() == Member.Status.ACTIVE)
                                .isPresent(),
                state.binding());
    }

    public PasskeyResponses.Options signup(String secret, String name, boolean consent, String address) {
        limits.check("passkey-options", address, null);
        var state = states.read("flow", secret);
        if (state.kind() != FLOW_SIGNUP) throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        if (accounts.byEmail(state.email())
                .filter(member -> member.status() == Member.Status.ACTIVE)
                .isPresent()) throw new BusinessException(MemberError.ACCOUNT_ALREADY_REGISTERED);
        String displayName = name == null || name.isBlank() ? "아임히어 회원" : name.strip();
        return registration(secret, state, REGISTER_SIGNUP, displayName, consent, "");
    }

    public PasskeyResponses.Options recovery(String secret, String code, String address) {
        limits.check("verify", address, null);
        var state = states.read("flow", secret);
        if (state.kind() != FLOW_RECOVER) throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        String hash = accounts.recoveryHash(state.memberId(), code);
        return registration(secret, state, REGISTER_RECOVER, "", false, hash);
    }

    private PasskeyResponses.Options registration(
            String flow,
            PasskeyState prior,
            PasskeyState.Kind kind,
            String name,
            boolean consent,
            String recoveryHash) {
        String id = VerificationTokens.create(), challenge = VerificationTokens.create();
        states.put(
                "ceremony",
                id,
                new PasskeyState(
                        kind,
                        prior.email(),
                        prior.memberId(),
                        VerificationTokens.hash(flow),
                        challenge,
                        name,
                        consent,
                        recoveryHash),
                Duration.ofMinutes(3));
        return new PasskeyResponses.Options(
                id,
                Map.of(
                        "challenge",
                        challenge,
                        "rp",
                        Map.of("id", settings.rpId(), "name", "I'm Hear"),
                        "user",
                        Map.of(
                                "id",
                                Base64.getUrlEncoder()
                                        .withoutPadding()
                                        .encodeToString(prior.memberId().getBytes(StandardCharsets.UTF_8)),
                                "name",
                                prior.email(),
                                "displayName",
                                name.isBlank() ? "아임히어 회원" : name),
                        "pubKeyCredParams",
                        List.of(Map.of("type", "public-key", "alg", -7)),
                        "timeout",
                        60000,
                        "attestation",
                        "none",
                        "authenticatorSelection",
                        Map.of("residentKey", "required", "requireResidentKey", true, "userVerification", "required"),
                        "extensions",
                        Map.of("credProps", true)));
    }

    public PasskeyResponses.Enrolled enroll(
            String secret, String ceremony, String response, String previousRefresh, String address) {
        limits.check("verify", address, null);
        var flow = states.read("flow", secret);
        var state = states.consume("ceremony", ceremony, VerificationTokens.hash(secret));
        if (!state.email().equals(flow.email())
                || !state.memberId().equals(flow.memberId())
                || !((state.kind() == REGISTER_SIGNUP && flow.kind() == FLOW_SIGNUP)
                        || (state.kind() == REGISTER_RECOVER && flow.kind() == FLOW_RECOVER)))
            throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        var credential = verifier.register(response, state.challenge());
        states.consume("flow", secret, "");
        try {
            return accounts.enroll(state, credential, previousRefresh);
        } catch (org.springframework.dao.DataIntegrityViolationException error) {
            Throwable cause = error;
            for (int depth = 0; cause != null && depth < 16; depth++, cause = cause.getCause()) {
                if (cause instanceof org.hibernate.exception.ConstraintViolationException constraint
                        && ("uk_member_email".equalsIgnoreCase(constraint.getConstraintName())
                                || "members.uk_member_email".equalsIgnoreCase(constraint.getConstraintName())))
                    throw new BusinessException(MemberError.ACCOUNT_ALREADY_REGISTERED, error);
            }
            throw error;
        }
    }

    public PasskeyResponses.Options loginOptions(String browser, String address) {
        limits.check("login", address, null);
        String id = VerificationTokens.create(), challenge = VerificationTokens.create();
        states.put(
                "ceremony",
                id,
                new PasskeyState(LOGIN, "", "", VerificationTokens.hash(browser), challenge, "", false, ""),
                Duration.ofMinutes(3));
        return new PasskeyResponses.Options(
                id,
                Map.of(
                        "challenge",
                        challenge,
                        "rpId",
                        settings.rpId(),
                        "timeout",
                        60000,
                        "allowCredentials",
                        List.of(),
                        "userVerification",
                        "required"));
    }

    public IssuedTokens login(
            String browser, String ceremony, String response, String previousRefresh, String address) {
        limits.check("login", address, null);
        var state = states.consume("ceremony", ceremony, VerificationTokens.hash(browser));
        if (state.kind() != LOGIN) throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        return accounts.authenticate(response, state.challenge(), previousRefresh);
    }

    public PasskeyResponses.Options recoveryCodeOptions(String memberId, String browser, String address) {
        limits.check("verify", address, null);
        String id = VerificationTokens.create(), challenge = VerificationTokens.create();
        var choices = accounts.credentialChoices(memberId);
        if (choices.isEmpty()) throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED);
        states.put(
                "ceremony",
                id,
                new PasskeyState(
                        RECOVERY_CODES, "", memberId, VerificationTokens.hash(browser), challenge, "", false, ""),
                Duration.ofMinutes(3));
        return new PasskeyResponses.Options(
                id,
                Map.of(
                        "challenge",
                        challenge,
                        "rpId",
                        settings.rpId(),
                        "timeout",
                        60000,
                        "allowCredentials",
                        choices,
                        "userVerification",
                        "required"));
    }

    public PasskeyResponses.Enrolled renewCodes(
            String memberId, String browser, String ceremony, String response, String previousRefresh, String address) {
        limits.check("verify", address, null);
        var state = states.consume("ceremony", ceremony, VerificationTokens.hash(browser));
        if (state.kind() != RECOVERY_CODES || !memberId.equals(state.memberId()))
            throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        return accounts.renewCodes(memberId, response, state.challenge(), previousRefresh);
    }

    public PasskeyResponses.Options enrollmentOptions(String memberId, String browser, String proof, String address) {
        limits.check("passkey-options", address, null);
        var member = accounts.registrationMember(memberId);
        return registration(
                browser,
                new PasskeyState(REGISTER_ADDITIONAL, member.email(), member.id(), "", "", "", false, ""),
                REGISTER_ADDITIONAL,
                member.displayName(),
                false,
                proof);
    }

    public IssuedTokens attach(
            String memberId, String browser, String ceremony, String response, String previousRefresh, String address) {
        limits.check("verify", address, null);
        var state = states.consume("ceremony", ceremony, VerificationTokens.hash(browser));
        if (state.kind() != REGISTER_ADDITIONAL || !state.memberId().equals(memberId))
            throw new BusinessException(MemberError.PASSKEY_FLOW_EXPIRED);
        return accounts.attachFirst(state, verifier.register(response, state.challenge()), previousRefresh);
    }
}
