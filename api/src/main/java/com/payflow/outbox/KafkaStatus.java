package com.payflow.outbox;

import java.time.Duration;
import org.apache.kafka.clients.admin.NewTopic;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Component;

/**
 * Sabe se o Kafka responde e garante que o tópico existe. Registra só as mudanças de estado, porque
 * os clientes do Kafka repetiriam o mesmo aviso a cada tentativa (veja logging.level no application.yml).
 * O tópico é criado aqui, e não na subida, para a api não depender do Kafka para subir.
 */
@Component
class KafkaStatus {

    private static final Logger log = LoggerFactory.getLogger(KafkaStatus.class);

    /** Mesmo sem nada a enviar, a queda aparece no log em até este intervalo. */
    private static final long RECHECK_NANOS = Duration.ofMinutes(1).toNanos();

    private enum State { UNKNOWN, UP, DOWN }

    private final KafkaAdmin admin;
    private final NewTopic topic;

    private State state = State.UNKNOWN;
    private long checkedAt;

    KafkaStatus(KafkaAdmin admin, @Value("${payflow.kafka.topic}") String topic) {
        this.admin = admin;
        this.topic = TopicBuilder.name(topic).partitions(1).replicas(1).build();
    }

    /** Fora do ar, confere de novo a cada chamada; a espera é o operation-timeout do application.yml. */
    synchronized boolean isReady() {
        if (state == State.UP && System.nanoTime() - checkedAt < RECHECK_NANOS) {
            return true;
        }
        try {
            admin.createOrModifyTopics(topic);
        } catch (RuntimeException ex) {
            reportFailure(ex);
            return false;
        }
        if (state == State.DOWN) {
            log.info("Kafka respondeu de novo; os eventos pendentes serão enviados");
        }
        state = State.UP;
        checkedAt = System.nanoTime();
        return true;
    }

    synchronized void reportFailure(Throwable cause) {
        if (state != State.DOWN) {
            log.warn("Kafka indisponível ({}); as transferências continuam e os eventos esperam no banco",
                    NestedExceptionUtils.getMostSpecificCause(cause).getClass().getSimpleName());
        }
        state = State.DOWN;
    }
}
