package com.payflow.ledger;

import java.time.Instant;
import java.util.UUID;

/**
 * amountCents tem sinal: negativo saiu da conta, positivo entrou. counterpartyName é o titular da
 * outra conta da transferência, e nulo no depósito.
 */
public record StatementItemResponse(
        UUID id, MovementType type, long amountCents, String counterpartyName, Instant createdAt) {}
