package com.payflow.ledger;

import java.time.Instant;
import java.util.UUID;

/** amountCents tem sinal: negativo saiu da conta, positivo entrou. */
public record StatementItemResponse(UUID id, MovementType type, long amountCents, Instant createdAt) {

    static StatementItemResponse from(LedgerEntry entry) {
        return new StatementItemResponse(
                entry.getId(), entry.getType(), entry.getAmountCents(), entry.getCreatedAt());
    }
}
