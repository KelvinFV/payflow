package com.payflow.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.outbox.OutboxPublisher;
import com.payflow.transfer.TransferTestBase;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Apoio dos testes de eventos: lê e escreve no tópico por fora da api e espera o consumidor dela. */
public abstract class EventTestBase extends TransferTestBase {

    protected static final String TOPIC = "payflow.transfers";

    protected static final Duration PATIENCE = Duration.ofSeconds(60);

    protected static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final TopicPartition PARTITION = new TopicPartition(TOPIC, 0);

    @Autowired
    protected OutboxPublisher publisher;

    /** Os outros testes deixam eventos na fila. Aqui ela começa vazia, e o tópico passa a existir. */
    @BeforeEach
    void emptyTheQueue() {
        publishAll();
    }

    @AfterEach
    void leaveKafkaReachable() {
        restoreKafka();
    }

    protected void publishAll() {
        Awaitility.await("fila de eventos vazia").atMost(PATIENCE).until(() -> {
            publisher.publishPending();
            return pending() == 0;
        });
    }

    protected long pending() {
        return jdbc.queryForObject("select count(*) from outbox_event where sent_at is null", Long.class);
    }

    /** Campos de um evento válido de transferência concluída, prontos para um teste estragar. */
    protected static Map<String, Object> completedEvent(UUID payer, UUID payee, long amountCents) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", UUID.randomUUID().toString());
        event.put("type", "transfer.completed");
        event.put("occurredAt", Instant.now().truncatedTo(ChronoUnit.MILLIS).toString());
        event.put("transferId", UUID.randomUUID().toString());
        event.put("payerAccountId", payer.toString());
        event.put("payeeAccountId", payee.toString());
        event.put("amountCents", amountCents);
        event.put("rejectionReason", null);
        return event;
    }

    protected static byte[] bytes(Object event) {
        String json = event instanceof String text ? text : MAPPER.writeValueAsString(event);
        return json.getBytes(StandardCharsets.UTF_8);
    }

    /** Põe as mensagens no tópico, na ordem, sem passar pela api. */
    protected static void send(List<byte[]> values, Map<String, String> headers) {
        try (KafkaProducer<String, byte[]> producer = new KafkaProducer<>(
                Map.of("bootstrap.servers", directKafkaServers()), new StringSerializer(), new ByteArraySerializer())) {
            for (byte[] value : values) {
                ProducerRecord<String, byte[]> message = new ProducerRecord<>(TOPIC, 0, "teste", value);
                headers.forEach((name, text) -> message.headers().add(name, text.getBytes(StandardCharsets.UTF_8)));
                producer.send(message).get(30, TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Falha ao escrever no Kafka de teste", e);
        }
    }

    protected static void send(Object event) {
        send(List.of(bytes(event)), Map.of());
    }

    protected static long topicEnd() {
        try (KafkaConsumer<String, String> consumer = reader()) {
            return consumer.endOffsets(List.of(PARTITION)).get(PARTITION);
        }
    }

    protected static List<ConsumerRecord<String, String>> messagesSince(long offset) {
        try (KafkaConsumer<String, String> consumer = reader()) {
            consumer.assign(List.of(PARTITION));
            consumer.seek(PARTITION, offset);
            long end = consumer.endOffsets(List.of(PARTITION)).get(PARTITION);
            List<ConsumerRecord<String, String>> messages = new ArrayList<>();
            long deadline = System.nanoTime() + PATIENCE.toNanos();
            while (consumer.position(PARTITION) < end) {
                assertThat(System.nanoTime()).as("prazo para ler o tópico").isLessThan(deadline);
                consumer.poll(Duration.ofMillis(200)).forEach(messages::add);
            }
            return messages;
        }
    }

    private static KafkaConsumer<String, String> reader() {
        return new KafkaConsumer<>(
                Map.of("bootstrap.servers", directKafkaServers(), "enable.auto.commit", "false"),
                new StringDeserializer(), new StringDeserializer());
    }

    protected static String field(ConsumerRecord<String, String> message, String name) {
        return MAPPER.readTree(message.value()).get(name).asString();
    }

    protected JsonNode notifications(UUID account) {
        Response response = get("/accounts/" + account + "/notifications?size=100");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.json();
    }

    protected long notificationCount(UUID account) {
        return notifications(account).get("totalItems").asLong();
    }

    protected List<JsonNode> awaitNotifications(UUID account, int count) {
        Awaitility.await("notificações da conta").atMost(PATIENCE).pollInterval(Duration.ofMillis(50))
                .until(() -> notificationCount(account) >= count);
        List<JsonNode> items = notifications(account).get("items").valueStream().toList();
        assertThat(items).hasSize(count);
        return items;
    }

    /** Há uma partição só: quando um evento novo foi tratado, todos os anteriores também foram. */
    protected void awaitConsumerToCatchUp() {
        UUID payer = newAccount();
        send(completedEvent(payer, newAccount(), 1));
        awaitNotifications(payer, 1);
    }
}
