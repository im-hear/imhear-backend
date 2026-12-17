package com.imhear.backend.domain.member.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "members")
public class Member {
    public enum Status {
        PENDING,
        ACTIVE
    }

    @Id
    @Column(length = 36)
    private String id;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(nullable = false, length = 30)
    private String displayName;

    @Column(nullable = false, length = 255)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status;

    @Column(nullable = false)
    private boolean investmentProfileConsent;

    @Column(nullable = false)
    private Instant consentedAt;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant verifiedAt;

    @Column(nullable = false)
    private long verificationGeneration;

    @Version
    private Long version;

    protected Member() {}

    public Member(
            String id,
            String email,
            String displayName,
            String passwordHash,
            boolean investmentProfileConsent,
            Instant now) {
        this.id = id;
        this.email = email;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.investmentProfileConsent = investmentProfileConsent;
        this.consentedAt = now;
        this.createdAt = now;
        this.status = Status.PENDING;
    }

    public long issueVerification() {
        return ++verificationGeneration;
    }

    public void activate(Instant now, String confirmedPasswordHash) {
        passwordHash = confirmedPasswordHash;
        status = Status.ACTIVE;
        verifiedAt = now;
    }

    public String id() {
        return id;
    }

    public String email() {
        return email;
    }

    public String displayName() {
        return displayName;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public Status status() {
        return status;
    }

    public boolean investmentProfileConsent() {
        return investmentProfileConsent;
    }

    public long verificationGeneration() {
        return verificationGeneration;
    }
}
