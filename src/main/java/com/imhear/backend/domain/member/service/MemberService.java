package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.MemberProfile;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.global.error.BusinessException;
import java.time.*;
import java.util.*;
import org.springframework.transaction.annotation.Transactional;

@Transactional("memberTransactionManager")
public class MemberService {
    private final MemberRepository members;
    private final EmailVerificationRepository verifications;
    private final Clock clock;

    public MemberService(MemberRepository members, EmailVerificationRepository verifications, Clock clock) {
        this.members = members;
        this.verifications = verifications;
        this.clock = clock;
    }

    public Optional<VerificationDelivery> register(
            String email,
            String displayName,
            String passwordHash,
            boolean investmentProfileConsent,
            String bindingHash) {
        if (members.findByEmail(email).isPresent()) {
            return Optional.empty();
        }
        var member = new Member(
                UUID.randomUUID().toString(),
                email,
                displayName,
                passwordHash,
                investmentProfileConsent,
                clock.instant());
        members.save(member);
        return Optional.of(issue(member, bindingHash));
    }

    public Optional<VerificationDelivery> resend(String email, String bindingHash) {
        var existing = members.findIdByEmail(email);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        var member = members.findLocked(existing.get()).orElseThrow();
        if (member.status() != Member.Status.PENDING) {
            return Optional.empty();
        }
        return Optional.of(issue(member, bindingHash));
    }

    private VerificationDelivery issue(Member member, String bindingHash) {
        String token = VerificationTokens.create();
        verifications.save(new EmailVerification(
                UUID.randomUUID().toString(),
                member,
                VerificationTokens.hash(token),
                member.issueVerification(),
                clock.instant().plus(Duration.ofMinutes(15)),
                bindingHash));
        return new VerificationDelivery(member.email(), token);
    }

    public void verify(String token, String bindingHash, String confirmedPasswordHash) {
        String hash = VerificationTokens.hash(token);
        var candidate = verifications
                .findMemberIdByTokenHash(hash)
                .orElseThrow(() -> new BusinessException(MemberError.EMAIL_VERIFICATION_INVALID));
        // 재발급과 인증은 회원 → 토큰 순서로 잠가 경쟁 요청도 한 번만 소비한다.
        var member = members.findLocked(candidate).orElseThrow();
        var verification = verifications.findLocked(hash).orElseThrow();
        if (!verification.usable(member, clock.instant(), bindingHash)) {
            throw new BusinessException(MemberError.EMAIL_VERIFICATION_INVALID);
        }
        verification.consume(clock.instant());
        member.activate(clock.instant(), confirmedPasswordHash);
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public Optional<PasswordCredential> credential(String email) {
        return members.findByEmail(email)
                .map(member -> new PasswordCredential(
                        member.id(), member.passwordHash(), member.status() == Member.Status.ACTIVE));
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public MemberProfile profile(String id) {
        var member = members.findById(id)
                .filter(value -> value.status() == Member.Status.ACTIVE)
                .orElseThrow(() -> new BusinessException(MemberError.MEMBER_NOT_ACTIVE));
        return new MemberProfile(member.id(), member.email(), member.displayName(), member.investmentProfileConsent());
    }
}
