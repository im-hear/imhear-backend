package com.imhear.backend.domain.member.service;

import com.imhear.backend.domain.member.repository.VerificationMailSender;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 해시 계산과 SMTP는 DB 트랜잭션 밖에서 수행한다. 메일 실패는 재발급으로 복구한다. */
public class RegistrationService {
    private final MemberService members;
    private final PasswordEncoder passwords;
    private final VerificationMailSender mail;

    public RegistrationService(MemberService members, PasswordEncoder passwords, VerificationMailSender mail) {
        this.members = members;
        this.passwords = passwords;
        this.mail = mail;
    }

    public void register(String email, String displayName, String password, boolean consent, String bindingHash) {
        String hash = passwords.encode(password);
        try {
            members.register(email, displayName, hash, consent, bindingHash).ifPresent(mail::send);
        } catch (DataIntegrityViolationException error) {
            Throwable cause = error;
            for (int depth = 0; cause != null && depth < 16; depth++, cause = cause.getCause()) {
                if (cause instanceof ConstraintViolationException constraint
                        && ("uk_member_email".equalsIgnoreCase(constraint.getConstraintName())
                                || "members.uk_member_email".equalsIgnoreCase(constraint.getConstraintName()))) {
                    return;
                }
            }
            throw error;
        }
    }

    public void resend(String email, String bindingHash) {
        members.resend(email, bindingHash).ifPresent(mail::send);
    }

    public void verify(String token, String bindingHash, String password) {
        members.verify(token, bindingHash, passwords.encode(password));
    }
}
