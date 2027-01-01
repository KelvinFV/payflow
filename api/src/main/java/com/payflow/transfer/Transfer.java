package com.payflow.transfer;

import com.payflow.shared.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/** Resultado definitivo de um pedido. Nunca é alterado, e por isso pode ser devolvido na repetição. */
@Entity
@Immutable
@Table(name = "transfer")
public class Transfer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String idempotencyKey;

    @Column(nullable = false)
    private UUID payerAccountId;

    @Column(nullable = false)
    private UUID payeeAccountId;

    @Column(nullable = false)
    private long amountCents;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransferStatus status;

    @Enumerated(EnumType.STRING)
    private ErrorCode rejectionReason;

    private UUID movementId;

    @Column(nullable = false)
    private Instant createdAt;

    protected Transfer() {
        // exigido pelo JPA
    }

    private Transfer(
            String idempotencyKey,
            CreateTransferRequest request,
            TransferStatus status,
            ErrorCode rejectionReason,
            UUID movementId,
            Instant createdAt) {
        this.idempotencyKey = idempotencyKey;
        this.payerAccountId = request.payerAccountId();
        this.payeeAccountId = request.payeeAccountId();
        this.amountCents = request.amountCents();
        this.status = status;
        this.rejectionReason = rejectionReason;
        this.movementId = movementId;
        this.createdAt = createdAt;
    }

    static Transfer completed(
            String idempotencyKey, CreateTransferRequest request, UUID movementId, Instant createdAt) {
        return new Transfer(idempotencyKey, request, TransferStatus.COMPLETED, null, movementId, createdAt);
    }

    static Transfer rejected(
            String idempotencyKey, CreateTransferRequest request, ErrorCode reason, Instant createdAt) {
        return new Transfer(idempotencyKey, request, TransferStatus.REJECTED, reason, null, createdAt);
    }

    boolean matches(CreateTransferRequest request) {
        return payerAccountId.equals(request.payerAccountId())
                && payeeAccountId.equals(request.payeeAccountId())
                && amountCents == request.amountCents();
    }

    public UUID getId() {
        return id;
    }

    public UUID getPayerAccountId() {
        return payerAccountId;
    }

    public UUID getPayeeAccountId() {
        return payeeAccountId;
    }

    public long getAmountCents() {
        return amountCents;
    }

    public TransferStatus getStatus() {
        return status;
    }

    public ErrorCode getRejectionReason() {
        return rejectionReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
