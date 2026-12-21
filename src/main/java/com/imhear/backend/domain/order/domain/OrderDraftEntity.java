package com.imhear.backend.domain.order.domain;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "order_drafts")
public class OrderDraftEntity {
    @Id
    @Column(length = 36)
    private String draftId;

    @Column(nullable = false, length = 36)
    private String memberId;

    @Column(nullable = false, length = 36)
    private String accountId;

    @Column(nullable = false, length = 36)
    private String requestKey;

    @Column(nullable = false, length = 6)
    private String symbol;

    @Column(nullable = false, length = 4)
    private String side;

    @Column(nullable = false, length = 6)
    private String orderType;

    private Long limitPrice;

    @Column(nullable = false)
    private long quantity;

    @Column(nullable = false)
    private long referencePrice;

    @Column(nullable = false, precision = 24, scale = 0)
    private BigDecimal estimatedAmount;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant expiresAt;

    protected OrderDraftEntity() {}

    public String draftId() {
        return draftId;
    }

    public String accountId() {
        return accountId;
    }

    public String symbol() {
        return symbol;
    }

    public String side() {
        return side;
    }

    public String orderType() {
        return orderType;
    }

    public Long limitPrice() {
        return limitPrice;
    }

    public long quantity() {
        return quantity;
    }

    public long referencePrice() {
        return referencePrice;
    }

    public BigDecimal estimatedAmount() {
        return estimatedAmount;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant expiresAt() {
        return expiresAt;
    }
}
