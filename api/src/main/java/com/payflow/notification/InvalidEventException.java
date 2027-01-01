package com.payflow.notification;

/** Mensagem que nunca vai ser aceita. O motivo é um texto fixo, sem nada do conteúdo recebido. */
class InvalidEventException extends RuntimeException {

    InvalidEventException(String reason) {
        super(reason);
    }
}
