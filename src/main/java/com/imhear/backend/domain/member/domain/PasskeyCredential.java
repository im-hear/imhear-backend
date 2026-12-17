package com.imhear.backend.domain.member.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "passkey_credentials")
public class PasskeyCredential {
    @Id
    @Column(length = 1400)
    private String id;

    @Column(nullable = false, length = 36)
    private String memberId;

    @Column(nullable = false, columnDefinition = "text")
    private String credentialRecord;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant lastUsedAt;

    @Version
    private Long version;

    protected PasskeyCredential() {}

    public PasskeyCredential(String id, String memberId, String record, Instant now) {
        this.id = id;
        this.memberId = memberId;
        this.credentialRecord = record;
        this.createdAt = now;
    }

    public String id() {
        return id;
    }

    public String memberId() {
        return memberId;
    }

    public String credentialRecord() {
        return credentialRecord;
    }

    public void authenticated(String record, Instant now) {
        credentialRecord = record;
        lastUsedAt = now;
    }
}
