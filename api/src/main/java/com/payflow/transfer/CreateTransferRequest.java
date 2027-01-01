package com.payflow.transfer;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CreateTransferRequest(
        @NotNull(message = "é obrigatório")
        UUID payerAccountId,

        @NotNull(message = "é obrigatório")
        UUID payeeAccountId,

        // Long e não long: a ausência precisa virar "é obrigatório", e não zero
        @NotNull(message = "é obrigatório")
        @Min(value = 1, message = "deve ser de 1 a " + MAX_AMOUNT_CENTS)
        @Max(value = MAX_AMOUNT_CENTS, message = "deve ser de 1 a " + MAX_AMOUNT_CENTS)
        Long amountCents) {

    static final long MAX_AMOUNT_CENTS = 100_000_000_000L;
}
