package com.payflow.transfer;

import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
        UUID id,
        UUID payerAccountId,
        UUID payeeAccountId,
        long amountCents,
        TransferStatus status,
        Instant createdAt) {

    static TransferResponse from(Transfer transfer) {
        return new TransferResponse(
                transfer.getId(),
                transfer.getPayerAccountId(),
                transfer.getPayeeAccountId(),
                transfer.getAmountCents(),
                transfer.getStatus(),
                transfer.getCreatedAt());
    }
}
