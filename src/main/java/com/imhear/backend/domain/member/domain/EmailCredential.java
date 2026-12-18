package com.imhear.backend.domain.member.domain;

import jakarta.persistence.*;

/** 이메일 비밀번호 자격은 선택적이다. 소셜 회원에게 가짜 비밀번호를 만들지 않는다. */
@Entity
@Table(name = "email_credentials")
public class EmailCredential {
    @Id
    @Column(length = 36)
    private String memberId;

    // 신규 자격은 null ID로 persist하고 식별자는 회원에서 파생한다.
    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(nullable = false, length = 255)
    private String passwordHash;

    protected EmailCredential() {}

    public EmailCredential(Member member, String passwordHash) {
        this.member = member;
        this.passwordHash = passwordHash;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public void confirmPassword(String hash) {
        passwordHash = hash;
    }
}
