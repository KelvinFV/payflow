package com.payflow.notification;

/** Motivos que o evento pode trazer. Não reusa ErrorCode, que também tem erros sem relação com rejeição. */
public enum RejectionReason {
    TRANSFER_LIMIT_EXCEEDED,
    DAILY_LIMIT_EXCEEDED,
    INSUFFICIENT_BALANCE
}
