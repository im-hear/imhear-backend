package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.PasskeyResponses;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.global.error.BusinessException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;

@Transactional("memberTransactionManager")
public class PasskeyAccountService {
    private final MemberRepository members;
    private final PasskeyCredentialRepository credentials;
    private final RecoveryCodeRepository codes;
    private final EmailCredentialRepository passwords;
    private final MemberTokenService tokens;
    private final PasskeyVerifier verifier;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public PasskeyAccountService(
            MemberRepository members,
            PasskeyCredentialRepository credentials,
            RecoveryCodeRepository codes,
            EmailCredentialRepository passwords,
            MemberTokenService tokens,
            PasskeyVerifier verifier,
            Clock clock) {
        this.members = members;
        this.credentials = credentials;
        this.codes = codes;
        this.passwords = passwords;
        this.tokens = tokens;
        this.verifier = verifier;
        this.clock = clock;
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public Optional<Member> byEmail(String email) {
        return members.findByEmail(email);
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public String recoveryHash(String memberId, String code) {
        String normalized = code.replaceAll("[-\\s]", "").toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-f0-9]{32}")) throw new BusinessException(MemberError.RECOVERY_PROOF_INVALID);
        String hash = VerificationTokens.hash("recovery:" + memberId + ":" + normalized);
        if (codes.findById(hash)
                .filter(value -> value.memberId().equals(memberId))
                .isEmpty()) throw new BusinessException(MemberError.RECOVERY_PROOF_INVALID);
        return hash;
    }

    public PasskeyResponses.Enrolled enroll(
            PasskeyState state, PasskeyVerifier.VerifiedCredential verified, String previousRefresh) {
        Member member;
        if (state.kind() == PasskeyState.Kind.REGISTER_RECOVER) {
            member = members.findLocked(state.memberId())
                    .orElseThrow(() -> new BusinessException(MemberError.RECOVERY_PROOF_INVALID));
            if (member.status() != Member.Status.ACTIVE
                    || !member.email().equals(state.email())
                    || codes.findById(state.recoveryHash())
                            .filter(code -> code.memberId().equals(member.id()))
                            .isEmpty()) throw new BusinessException(MemberError.RECOVERY_PROOF_INVALID);
            // 회원 잠금 아래 로그인 발급·폐기를 직렬화해 복구 직후 이전 인증으로 토큰을 재발급하지 못하게 한다.
            tokens.logoutAll(new MemberIdentity(member.id()));
            credentials.deleteForMember(member.id());
        } else {
            var existing = members.findIdByEmail(state.email());
            member = existing.isPresent()
                    ? members.findLocked(existing.get()).orElseThrow()
                    : new Member(
                            state.memberId(),
                            state.email(),
                            state.displayName(),
                            state.investmentConsent(),
                            clock.instant());
            if (member.status() != Member.Status.PENDING || !member.id().equals(state.memberId()))
                throw new BusinessException(MemberError.ACCOUNT_ALREADY_REGISTERED);
            member.completeSignup(state.displayName(), state.investmentConsent(), clock.instant());
            members.saveAndFlush(member);
        }
        if (credentials.existsById(verified.id())) throw new BusinessException(MemberError.PASSKEY_ALREADY_REGISTERED);
        if (state.kind() == PasskeyState.Kind.REGISTER_SIGNUP) passwords.deleteById(member.id());
        credentials.saveAndFlush(new PasskeyCredential(verified.id(), member.id(), verified.record(), clock.instant()));
        return issueWithCodes(member, previousRefresh);
    }

    private PasskeyResponses.Enrolled issueWithCodes(Member member, String previousRefresh) {
        codes.deleteForMember(member.id());
        var plaintext = new ArrayList<String>();
        for (int i = 0; i < 8; i++) {
            byte[] bytes = new byte[16];
            random.nextBytes(bytes);
            String raw = HexFormat.of().formatHex(bytes);
            plaintext.add(String.join("-", raw.split("(?<=\\G.{4})")));
            codes.save(new RecoveryCode(
                    VerificationTokens.hash("recovery:" + member.id() + ":" + raw), member.id(), clock.instant()));
        }
        codes.flush();
        return new PasskeyResponses.Enrolled(
                tokens.login(new MemberIdentity(member.id()), previousRefresh), List.copyOf(plaintext));
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public java.util.List<java.util.Map<String, String>> credentialChoices(String memberId) {
        return credentials.findByMemberId(memberId).stream()
                .map(value -> java.util.Map.of("type", "public-key", "id", value.id()))
                .toList();
    }

    public PasskeyResponses.Enrolled renewCodes(
            String memberId, String response, String challenge, String previousRefresh) {
        var member = authenticateCredential(response, challenge, memberId);
        tokens.logoutAll(new MemberIdentity(member.id()));
        return issueWithCodes(member, previousRefresh);
    }

    public com.imhear.backend.domain.member.dto.IssuedTokens authenticate(
            String response, String challenge, String previousRefresh) {
        var member = authenticateCredential(response, challenge, null);
        return tokens.login(new MemberIdentity(member.id()), previousRefresh);
    }

    public void verifyOrderCredential(String memberId, String response, String challenge) {
        authenticateCredential(response, challenge, Objects.requireNonNull(memberId));
    }

    private Member authenticateCredential(String response, String challenge, String expectedMember) {
        String id = verifier.credentialId(response);
        var candidate = credentials
                .findById(id)
                .orElseThrow(() -> new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED));
        if (expectedMember != null && !expectedMember.equals(candidate.memberId()))
            throw new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED);
        var member = members.findLocked(candidate.memberId())
                .filter(value -> value.status() == Member.Status.ACTIVE)
                .orElseThrow(() -> new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED));
        var credential = credentials
                .findLocked(id)
                .filter(value -> member.id().equals(value.memberId()))
                .orElseThrow(() -> new BusinessException(MemberError.PASSKEY_VERIFICATION_FAILED));
        credential.authenticated(
                verifier.authenticate(
                        response, challenge, credential.credentialRecord(), member.id(), expectedMember == null),
                clock.instant());
        credentials.flush();
        return member;
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public com.imhear.backend.domain.member.dto.MemberProfile registrationMember(String memberId) {
        var member = members.findById(memberId)
                .filter(m -> m.status() == Member.Status.ACTIVE)
                .orElseThrow(() -> new BusinessException(MemberError.MEMBER_NOT_ACTIVE));
        if (credentials.existsByMemberId(memberId)) throw new BusinessException(MemberError.PASSKEY_ALREADY_REGISTERED);
        return new com.imhear.backend.domain.member.dto.MemberProfile(
                member.id(), member.email(), member.displayName(), member.investmentProfileConsent());
    }

    public com.imhear.backend.domain.member.dto.IssuedTokens attachFirst(
            PasskeyState proof, PasskeyVerifier.VerifiedCredential verified, String previousRefresh) {
        var member = members.findLocked(proof.memberId())
                .filter(m -> m.status() == Member.Status.ACTIVE)
                .orElseThrow(() -> new BusinessException(MemberError.MEMBER_NOT_ACTIVE));
        if (credentials.existsByMemberId(member.id()) || credentials.existsById(verified.id()))
            throw new BusinessException(MemberError.PASSKEY_ALREADY_REGISTERED);
        String hash = passwords
                .findById(member.id())
                .map(EmailCredential::passwordHash)
                .orElse("");
        if (!VerificationTokens.hash("password-version:" + hash).equals(proof.recoveryHash()))
            throw new BusinessException(MemberError.PASSWORD_REAUTHENTICATION_FAILED);
        credentials.saveAndFlush(new PasskeyCredential(verified.id(), member.id(), verified.record(), clock.instant()));
        tokens.logoutAll(new MemberIdentity(member.id()));
        return tokens.login(new MemberIdentity(member.id()), previousRefresh);
    }
}
