package com.imhear.backend.domain.member.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "member_recovery_codes")
public class RecoveryCode {
    @Id
    @Column(length = 64)
    private String codeHash;

    @Column(nullable = false, length = 36)
    private String memberId;

    @Column(nullable = false)
    private Instant createdAt;

    protected RecoveryCode() {}

    public RecoveryCode(String codeHash, String memberId, Instant now) {
        this.codeHash = codeHash;
        this.memberId = memberId;
        this.createdAt = now;
    }

    public String memberId() {
        return memberId;
    }
}
