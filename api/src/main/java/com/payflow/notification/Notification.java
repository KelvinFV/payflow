package com.payflow.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Só leitura: a gravação é um INSERT próprio no NotificationService, que ignora duplicatas. */
@Entity
@Immutable
@Table(name = "notification")
public class Notification {

    @Id
    private UUID id;

    @Column(nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationType type;

    @Column(nullable = false)
    private UUID transferId;

    @Column(nullable = false)
    private long amountCents;

    @Enumerated(EnumType.STRING)
    private RejectionReason rejectionReason;

    @Column(nullable = false)
    private Instant createdAt;

    protected Notification() {
        // exigido pelo JPA
    }

    public UUID getId() {
        return id;
    }

    public NotificationType getType() {
        return type;
    }

    public UUID getTransferId() {
        return transferId;
    }

    public long getAmountCents() {
        return amountCents;
    }

    public RejectionReason getRejectionReason() {
        return rejectionReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
