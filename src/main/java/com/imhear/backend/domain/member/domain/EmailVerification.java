package com.imhear.backend.domain.member.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "email_verifications")
public class EmailVerification {
    @Id
    @Column(length = 36)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @Column(nullable = false, length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private long generation;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant usedAt;

    @Column(nullable = false, length = 64)
    private String bindingHash;

    protected EmailVerification() {}

    public EmailVerification(
            String id, Member member, String tokenHash, long generation, Instant expiresAt, String bindingHash) {
        this.id = id;
        this.member = member;
        this.tokenHash = tokenHash;
        this.generation = generation;
        this.expiresAt = expiresAt;
        this.bindingHash = bindingHash;
    }

    public String memberId() {
        return member.id();
    }

    public boolean usable(Member owner, Instant now, String bindingHash) {
        return this.bindingHash.equals(bindingHash)
                && usedAt == null
                && expiresAt.isAfter(now)
                && generation == owner.verificationGeneration()
                && owner.status() == Member.Status.PENDING;
    }

    public void consume(Instant now) {
        usedAt = now;
    }
}
