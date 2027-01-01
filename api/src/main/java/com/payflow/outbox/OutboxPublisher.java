package com.payflow.outbox;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Leva os eventos pendentes ao Kafka, em ordem. A entrega é "pelo menos uma vez". */
@Service
public class OutboxPublisher {

    private static final int BATCH_SIZE = 50;

    /**
     * Depois disto nenhum envio novo começa. Somado ao pior envio (max.block.ms + SEND_TIMEOUT), o lote
     * termina em cerca de 18 s, abaixo dos 30 s de idle_in_transaction_session_timeout.
     */
    private static final long BATCH_NANOS = Duration.ofSeconds(5).toNanos();

    /** Só uma rede de segurança: o delivery.timeout.ms do produtor vence antes. */
    private static final Duration SEND_TIMEOUT = Duration.ofSeconds(10);

    /** Número arbitrário que identifica o publicador entre os bloqueios consultivos do banco. */
    private static final long PUBLISHER_LOCK = 7_295_683_001L;

    private record PendingEvent(long sequence, String eventKey, String payload) {}

    private record Batch(int sent, boolean hasMore) {}

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final KafkaTemplate<String, String> kafka;
    private final KafkaStatus kafkaStatus;
    private final String topic;

    public OutboxPublisher(
            JdbcClient jdbc,
            TransactionTemplate transaction,
            KafkaTemplate<String, String> kafka,
            KafkaStatus kafkaStatus,
            @Value("${payflow.kafka.topic}") String topic) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.kafka = kafka;
        this.kafkaStatus = kafkaStatus;
        this.topic = topic;
    }

    /**
     * Envia tudo o que está pendente ou para na primeira falha, deixando o resto para a próxima chamada.
     *
     * @return quantos eventos foram confirmados pelo Kafka e marcados como enviados
     */
    public int publishPending() {
        int sent = 0;
        Batch batch;
        do {
            // Antes da transação, para não prender uma conexão do banco enquanto o Kafka não responde
            if (!kafkaStatus.isReady()) {
                return sent;
            }
            batch = transaction.execute(_ -> publishBatch());
            sent += batch.sent();
        } while (batch.hasMore());
        return sent;
    }

    private Batch publishBatch() {
        // Um publicador por vez entre todas as instâncias. Com FOR UPDATE SKIP LOCKED, uma segunda
        // instância pularia as linhas da primeira e poderia entregar antes um evento mais novo.
        if (!jdbc.sql("SELECT pg_try_advisory_xact_lock(:lock)")
                .param("lock", PUBLISHER_LOCK)
                .query(Boolean.class)
                .single()) {
            return new Batch(0, false);
        }
        List<PendingEvent> pending = jdbc.sql("""
                SELECT sequence, event_key, payload
                FROM outbox_event
                WHERE sent_at IS NULL
                ORDER BY sequence
                LIMIT :limit
                """)
                .param("limit", BATCH_SIZE)
                .query(PendingEvent.class)
                .list();

        long start = System.nanoTime();
        int sent = 0;
        for (PendingEvent event : pending) {
            if (System.nanoTime() - start > BATCH_NANOS) {
                return new Batch(sent, true);
            }
            if (!send(event)) {
                // Retornar normalmente confirma a transação e mantém marcados os que já foram
                return new Batch(sent, false);
            }
            jdbc.sql("UPDATE outbox_event SET sent_at = :sentAt WHERE sequence = :sequence")
                    .param("sentAt", OffsetDateTime.now(ZoneOffset.UTC))
                    .param("sequence", event.sequence())
                    .update();
            sent++;
        }
        return new Batch(sent, pending.size() == BATCH_SIZE);
    }

    /** Espera a confirmação de um evento antes do próximo: assim uma falha nunca deixa um mais novo passar. */
    private boolean send(PendingEvent event) {
        try {
            kafka.send(topic, event.eventKey(), event.payload())
                    .get(SEND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            return true;
        } catch (InterruptedException _) {
            // A api está parando; o evento continua pendente
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException ex) {
            kafkaStatus.reportFailure(ex.getCause());
            return false;
        } catch (TimeoutException | RuntimeException ex) {
            kafkaStatus.reportFailure(ex);
            return false;
        }
    }
}
