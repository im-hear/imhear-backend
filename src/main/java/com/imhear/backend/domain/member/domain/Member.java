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

    public Member(String id, String email, String displayName, boolean investmentProfileConsent, Instant now) {
        this.id = id;
        this.email = email;
        this.displayName = displayName;
        this.investmentProfileConsent = investmentProfileConsent;
        this.consentedAt = now;
        this.createdAt = now;
        this.status = Status.PENDING;
    }

    public void completeSignup(String name, boolean consent, Instant now) {
        displayName = name;
        investmentProfileConsent = consent;
        consentedAt = now;
        activate(now);
    }

    public long issueVerification() {
        return ++verificationGeneration;
    }

    public void activate(Instant now) {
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
