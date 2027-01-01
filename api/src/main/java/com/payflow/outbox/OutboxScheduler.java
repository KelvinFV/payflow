package com.payflow.outbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Aciona o publicador. Separado dele para os testes desligarem o agendamento e chamarem publishPending. */
@Component
@ConditionalOnProperty(name = "payflow.outbox.scheduler-enabled", havingValue = "true", matchIfMissing = true)
class OutboxScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxScheduler.class);

    private final OutboxPublisher publisher;
    private boolean failing;

    OutboxScheduler(OutboxPublisher publisher) {
        this.publisher = publisher;
    }

    @Scheduled(fixedDelayString = "${payflow.outbox.interval}")
    void publish() {
        try {
            publisher.publishPending();
            failing = false;
        } catch (RuntimeException ex) {
            // Só chega aqui falha do banco. Um aviso por queda: o agendador repetiria o erro a cada segundo
            if (!failing) {
                log.warn("Falha ao publicar os eventos pendentes ({}); nova tentativa em instantes",
                        ex.getClass().getSimpleName());
            }
            failing = true;
        }
    }
}
