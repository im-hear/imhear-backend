package com.imhear.backend.domain.order.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "order_executions")
public class ExecutionEntity {
    @Id
    @Column(length = 36)
    private String draftId;

    @Column(nullable = false, length = 36)
    private String memberId;

    @Column(nullable = false, length = 36)
    private String accountId;

    @Column(nullable = false, length = 36)
    private String claimToken;

    @Column(nullable = false, length = 12)
    private String status;

    @Column(length = 32)
    private String orderNumber;

    @Column(nullable = false)
    private Instant updatedAt;

    @Column(length = 80)
    private String failureCode;

    @Column(name = "pending_account", length = 36, insertable = false, updatable = false)
    private String pendingAccount;

    protected ExecutionEntity() {}
}
