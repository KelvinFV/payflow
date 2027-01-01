package com.payflow.ledger;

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

/** Uma perna de um movimento: valor negativo é débito, positivo é crédito. Nunca é alterada. */
@Entity
@Immutable
@Table(name = "ledger_entry")
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID movementId;

    @Column(nullable = false)
    private UUID accountId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MovementType type;

    @Column(nullable = false)
    private long amountCents;

    @Column(nullable = false)
    private Instant createdAt;

    protected LedgerEntry() {
        // exigido pelo JPA
    }

    LedgerEntry(UUID movementId, UUID accountId, MovementType type, long amountCents, Instant createdAt) {
        this.movementId = movementId;
        this.accountId = accountId;
        this.type = type;
        this.amountCents = amountCents;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public MovementType getType() {
        return type;
    }

    public long getAmountCents() {
        return amountCents;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
