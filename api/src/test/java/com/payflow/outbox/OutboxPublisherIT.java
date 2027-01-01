package com.payflow.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.EventTestBase;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

/** Envio dos eventos ao Kafka, com ele no ar, fora do ar e caindo no meio do lote. */
@ExtendWith(OutputCaptureExtension.class)
class OutboxPublisherIT extends EventTestBase {

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaStatus kafkaStatus;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private TransactionTemplate transaction;

    /** Cai logo antes do terceiro envio. O resto é o produtor de verdade, com a configuração da api. */
    private static final class CutAtThirdSend extends KafkaTemplate<String, String> {

        private int sends;

        CutAtThirdSend(ProducerFactory<String, String> producers) {
            super(producers);
            setProducerListener(new ProducerListener<>() {});
        }

        @Override
        public CompletableFuture<SendResult<String, String>> send(String topic, String key, String data) {
            if (++sends == 3) {
                cutKafka();
            }
            return super.send(topic, key, data);
        }
    }

    @Test
    void sendsTheSavedEventAndMarksItAsSent() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        long start = topicEnd();
        completed(payer, payee, 100);
        assertThat(sentAt(payer)).containsOnlyNulls();

        assertThat(publisher.publishPending()).isEqualTo(1);

        assertThat(sentAt(payer)).hasSize(1).doesNotContainNull();
        assertThat(messagesSince(start)).singleElement().satisfies(message -> {
            assertThat(message.key()).isEqualTo(payer.toString());
            assertThat(message.value()).isEqualTo(eventsFor(payer).getFirst().get("payload"));
        });

        assertThat(publisher.publishPending()).isZero();
        assertThat(messagesSince(start)).hasSize(1);
    }

    @Test
    void kafkaOutageHoldsTheEventsAndNotTheTransfers(CapturedOutput log) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        long start = topicEnd();
        List<UUID> transfers = new ArrayList<>();
        cutKafka();

        // completed exige o 201. Na primeira tentativa o envio falha; na segunda, a queda já é conhecida
        for (int i = 1; i <= 2; i++) {
            transfers.add(completed(payer, payee, i));
            assertThat(publisher.publishPending()).isZero();
            assertThat(sentAt(payer)).hasSize(i).containsOnlyNulls();
        }
        assertThat(messagesSince(start)).isEmpty();
        assertThat(log.getAll()).contains("Kafka indisponível")
                .doesNotContain(payer.toString(), payee.toString(), transfers.getFirst().toString());

        restoreKafka();
        publishAll();

        assertThat(sentAt(payer)).hasSize(2).doesNotContainNull();
        assertThat(transferIds(messagesSince(start), payer)).isEqualTo(transfers);
        assertThat(awaitNotifications(payer, 2)).extracting(item -> item.get("transferId").asString())
                .containsExactly(transfers.get(1).toString(), transfers.get(0).toString());
        awaitNotifications(payee, 2);
    }

    @Test
    void outageInTheMiddleOfTheBatchKeepsTheConfirmedAndTheOrder() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        List<UUID> transfers = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            transfers.add(completed(payer, payee, i));
        }
        long start = topicEnd();
        OutboxPublisher interrupted = new OutboxPublisher(jdbcClient, transaction,
                new CutAtThirdSend(kafkaTemplate.getProducerFactory()), kafkaStatus, TOPIC);

        assertThat(interrupted.publishPending()).isEqualTo(2);

        assertThat(sentAt(payer).subList(0, 2)).doesNotContainNull();
        assertThat(sentAt(payer).subList(2, 5)).containsOnlyNulls();
        assertThat(transferIds(messagesSince(start), payer)).isEqualTo(transfers.subList(0, 2));

        restoreKafka();
        publishAll();

        assertThat(sentAt(payer)).hasSize(5).doesNotContainNull();
        assertThat(transferIds(messagesSince(start), payer)).isEqualTo(transfers);
        awaitNotifications(payer, 5);
    }

    /** Sessenta eventos passam do tamanho do lote, e quatro publicadores imitam quatro instâncias da api. */
    @Test
    void simultaneousPublishersSendEachEventOnceInThePayerOrder() throws Exception {
        UUID first = accountWith(1_000);
        UUID second = accountWith(1_000);
        List<UUID> fromFirst = new ArrayList<>();
        List<UUID> fromSecond = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            fromFirst.add(completed(first, second, 1));
            fromSecond.add(completed(second, first, 1));
        }
        long start = topicEnd();
        List<Callable<Response>> publishers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            publishers.add(() -> {
                publisher.publishPending();
                return null;
            });
        }

        sendTogether(publishers);
        publishAll();

        List<ConsumerRecord<String, String>> messages = messagesSince(start);
        assertThat(messages).hasSize(60);
        assertThat(transferIds(messages, first)).isEqualTo(fromFirst);
        assertThat(transferIds(messages, second)).isEqualTo(fromSecond);
    }

    /** A ordem dos eventos é a ordem em que o dinheiro saiu, mesmo com as requisições misturadas. */
    @Test
    void simultaneousTransfersKeepTheLedgerOrder() throws Exception {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        long start = topicEnd();
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            requests.add(() -> transfer(payer, payee, 10));
        }

        sendTogether(requests).forEach(response -> assertCompleted(response));
        publishAll();

        List<Instant> movements = transferIds(messagesSince(start), payer).stream()
                .map(id -> jdbc.queryForObject("""
                        select e.created_at from ledger_entry e join transfer t on t.movement_id = e.movement_id
                        where t.id = ? and e.account_id = ?""", java.sql.Timestamp.class, id, payer).toInstant())
                .toList();
        assertThat(movements).hasSize(20).isSorted();
    }

    private List<Object> sentAt(UUID payer) {
        return eventsFor(payer).stream().map(event -> event.get("sent_at")).toList();
    }

    private static List<UUID> transferIds(List<ConsumerRecord<String, String>> messages, UUID payer) {
        return messages.stream().filter(message -> payer.toString().equals(message.key()))
                .map(message -> UUID.fromString(field(message, "transferId"))).toList();
    }
}
