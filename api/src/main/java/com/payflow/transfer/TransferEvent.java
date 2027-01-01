package com.payflow.transfer;

import com.payflow.shared.ErrorCode;
import java.time.Instant;
import java.util.UUID;

/** Conteúdo do evento no tópico. Os nomes dos campos são contrato, e nenhum deles identifica o titular. */
record TransferEvent(
        UUID eventId,
        String type,
        Instant occurredAt,
        UUID transferId,
        UUID payerAccountId,
        UUID payeeAccountId,
        long amountCents,
        ErrorCode rejectionReason) {

    static TransferEvent of(Transfer transfer) {
        return new TransferEvent(
                UUID.randomUUID(),
                transfer.getStatus() == TransferStatus.COMPLETED ? "transfer.completed" : "transfer.rejected",
                transfer.getCreatedAt(),
                transfer.getId(),
                transfer.getPayerAccountId(),
                transfer.getPayeeAccountId(),
                transfer.getAmountCents(),
                transfer.getRejectionReason());
    }
}
