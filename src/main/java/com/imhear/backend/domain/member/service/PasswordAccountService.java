package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.domain.*;
import com.imhear.backend.domain.member.dto.*;
import com.imhear.backend.domain.member.exception.MemberError;
import com.imhear.backend.domain.member.repository.*;
import com.imhear.backend.global.error.BusinessException;
import java.time.Clock;
import org.springframework.transaction.annotation.Transactional;

/** 이메일 확인 후 회원 확정·자격 갱신. 비밀번호 해시는 트랜잭션 밖에서 계산한다. */
@Transactional("memberTransactionManager")
public class PasswordAccountService {
    private final MemberRepository members;
    private final EmailCredentialRepository passwords;
    private final PasskeyCredentialRepository passkeys;
    private final MemberTokenService tokens;
    private final Clock clock;

    public PasswordAccountService(
            MemberRepository members,
            EmailCredentialRepository passwords,
            PasskeyCredentialRepository passkeys,
            MemberTokenService tokens,
            Clock clock) {
        this.members = members;
        this.passwords = passwords;
        this.passkeys = passkeys;
        this.tokens = tokens;
        this.clock = clock;
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public void validateSignup(PasskeyState proof) {
        members.findByEmail(proof.email()).ifPresent(member -> {
            if (member.status() != Member.Status.PENDING || !member.id().equals(proof.memberId()))
                throw new BusinessException(MemberError.ACCOUNT_ALREADY_REGISTERED);
        });
    }

    public IssuedTokens signup(PasskeyState proof, String name, boolean consent, String hash, String previousRefresh) {
        var id = members.findIdByEmail(proof.email());
        var member = id.isPresent()
                ? members.findLocked(id.get()).orElseThrow()
                : new Member(proof.memberId(), proof.email(), name, consent, clock.instant());
        if (member.status() != Member.Status.PENDING || !member.id().equals(proof.memberId()))
            throw new BusinessException(MemberError.ACCOUNT_ALREADY_REGISTERED);
        member.completeSignup(name, consent, clock.instant());
        members.saveAndFlush(member);
        savePassword(member, hash);
        return tokens.login(new MemberIdentity(member.id()), previousRefresh);
    }

    public IssuedTokens login(PasswordCredential snapshot, String previousRefresh) {
        var member = activeLocked(snapshot.memberId());
        var current = passwords
                .findById(member.id())
                .orElseThrow(() -> new BusinessException(MemberError.AUTHENTICATION_FAILED));
        // 비밀번호 확인 뒤 복구가 끼어들면 이전 해시로 새 로그인 연결을 발급하지 않는다.
        if (!current.passwordHash().equals(snapshot.passwordHash()))
            throw new BusinessException(MemberError.AUTHENTICATION_FAILED);
        return tokens.login(new MemberIdentity(member.id()), previousRefresh);
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public void validateReset(PasskeyState proof) {
        // 계정 존재 안내는 PASSWORD_RESET 이메일 소유 확인 이후에만 허용한다.
        if (members.findById(proof.memberId())
                .filter(member -> member.status() == Member.Status.ACTIVE
                        && member.email().equals(proof.email()))
                .isEmpty()) {
            throw new BusinessException(MemberError.ACCOUNT_NOT_FOUND);
        }
    }

    public void reset(PasskeyState proof, String hash) {
        var member = activeLocked(proof.memberId());
        if (!member.email().equals(proof.email())) throw new BusinessException(MemberError.EMAIL_VERIFICATION_INVALID);
        tokens.logoutAll(new MemberIdentity(member.id()));
        savePassword(member, hash);
        // 이메일만으로 기존 패스키를 삭제하거나 대체하지 않는다.
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public String passwordHash(String memberId) {
        return passwords.findById(memberId).map(EmailCredential::passwordHash).orElse(null);
    }

    @Transactional(value = "memberTransactionManager", readOnly = true)
    public PasswordRequests.SecurityState security(String memberId) {
        if (members.findById(memberId)
                .filter(m -> m.status() == Member.Status.ACTIVE)
                .isEmpty()) throw new BusinessException(MemberError.MEMBER_NOT_ACTIVE);
        return new PasswordRequests.SecurityState(passwords.existsById(memberId), passkeys.existsByMemberId(memberId));
    }

    private Member activeLocked(String memberId) {
        return members.findLocked(memberId)
                .filter(m -> m.status() == Member.Status.ACTIVE)
                .orElseThrow(() -> new BusinessException(MemberError.AUTHENTICATION_FAILED));
    }

    private void savePassword(Member member, String hash) {
        var existing = passwords.findById(member.id());
        if (existing.isPresent()) existing.get().confirmPassword(hash);
        else passwords.save(new EmailCredential(member, hash));
        passwords.flush();
    }
}
