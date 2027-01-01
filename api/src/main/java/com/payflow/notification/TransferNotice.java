package com.payflow.notification;

import java.time.Instant;
import java.util.UUID;

/** Evento de transferência já conferido. rejectionReason só existe na rejeitada. */
public record TransferNotice(
        UUID eventId,
        Instant occurredAt,
        UUID transferId,
        UUID payerAccountId,
        UUID payeeAccountId,
        long amountCents,
        RejectionReason rejectionReason) {}
