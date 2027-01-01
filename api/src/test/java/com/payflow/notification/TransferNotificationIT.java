package com.payflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.EventTestBase;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/** Da transferência por HTTP à notificação lida por HTTP, com repetição de evento e falha do banco. */
@ExtendWith(OutputCaptureExtension.class)
class TransferNotificationIT extends EventTestBase {

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void completedTransferNotifiesBothAccounts() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        JsonNode transfer = transfer(payer, payee, 300).json();

        publishAll();

        assertItem(awaitNotifications(payer, 1).getFirst(), "TRANSFER_SENT", transfer.get("id").asString(), 300, null);
        assertItem(awaitNotifications(payee, 1).getFirst(),
                "TRANSFER_RECEIVED", transfer.get("id").asString(), 300, null);
        for (UUID account : List.of(payer, payee)) {
            assertThat(notifications(account).get("items").get(0).get("createdAt").asString())
                    .isEqualTo(transfer.get("createdAt").asString());
        }
    }

    @Test
    void rejectedTransfersNotifyOnlyThePayerWithTheReason() {
        stayAwayFromMidnight();
        UUID payer = accountWith(DAILY_LIMIT);
        UUID poor = accountWith(10);
        UUID payee = accountWith(0);
        UUID other = accountWith(0);
        completed(payer, other, MAX_AMOUNT);
        completed(payer, other, MAX_AMOUNT);
        assertProblem(transfer(payer, payee, 1), 422, "DAILY_LIMIT_EXCEEDED");
        assertProblem(transfer(payer, payee, MAX_AMOUNT + 1), 422, "TRANSFER_LIMIT_EXCEEDED");
        assertProblem(transfer(poor, payee, 11), 422, "INSUFFICIENT_BALANCE");

        publishAll();

        List<JsonNode> ofPayer = awaitNotifications(payer, 4);
        assertItem(ofPayer.get(0), "TRANSFER_REJECTED", null, MAX_AMOUNT + 1, "TRANSFER_LIMIT_EXCEEDED");
        assertItem(ofPayer.get(1), "TRANSFER_REJECTED", null, 1, "DAILY_LIMIT_EXCEEDED");
        assertItem(awaitNotifications(poor, 1).getFirst(), "TRANSFER_REJECTED", null, 11, "INSUFFICIENT_BALANCE");
        // A do pagador e a do recebedor sairiam juntas, então aqui já teria aparecido
        assertThat(notificationCount(payee)).isZero();
    }

    @Test
    void eventPublishedTwiceNotifiesOnce() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        long start = topicEnd();
        completed(payer, payee, 100);
        assertProblem(transfer(payer, payee, 5_000), 422, "INSUFFICIENT_BALANCE");
        publishAll();

        // Como se a api tivesse caído entre a confirmação do Kafka e a marcação no banco
        assertThat(jdbc.update("update outbox_event set sent_at = null where event_key = ?", payer.toString()))
                .isEqualTo(2);
        publishAll();

        assertThat(messagesSince(start)).hasSize(4);
        awaitConsumerToCatchUp();
        awaitNotifications(payer, 2);
        awaitNotifications(payee, 1);
    }

    /**
     * A primeira thread grava e segura a transação até a segunda ficar presa na chave única. Se a
     * primeira confirma, a segunda não grava nada; se desfaz, a segunda grava. Sempre sobra uma.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void eventProcessedByTwoThreadsNotifiesOnce(boolean firstCommits) throws Exception {
        UUID payer = newAccount();
        UUID payee = newAccount();
        TransferNotice notice = new TransferNotice(UUID.randomUUID(), Instant.now().truncatedTo(ChronoUnit.MILLIS),
                UUID.randomUUID(), payer, payee, 100, null);
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<?> second = transaction.execute(status -> {
                notificationService.record(notice);
                Future<?> other = pool.submit(() -> notificationService.record(notice));
                awaitInsertBlocked(true);
                if (!firstCommits) {
                    status.setRollbackOnly();
                }
                return other;
            });
            // Uma falha na segunda chegaria aqui
            second.get(30, TimeUnit.SECONDS);
        }

        assertItem(awaitNotifications(payer, 1).getFirst(),
                "TRANSFER_SENT", notice.transferId().toString(), 100, null);
        awaitNotifications(payee, 1);
    }

    /** Com a tabela bloqueada, a gravação falha pelo prazo de bloqueio de 5 s, como em um banco com problemas. */
    @Test
    void temporaryDatabaseFailureIsRetriedWithoutLosingTheNotification(CapturedOutput log) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        UUID first = completed(payer, payee, 100);
        UUID second = completed(payer, payee, 200);
        awaitConsumerToCatchUp();

        transaction.executeWithoutResult(status -> {
            jdbc.execute("lock table notification in access exclusive mode");
            publishAll();
            awaitInsertBlocked(true);
            // A primeira tentativa desiste e vem outra
            awaitInsertBlocked(false);
            awaitInsertBlocked(true);
        });

        assertThat(awaitNotifications(payer, 2)).extracting(item -> item.get("transferId").asString())
                .containsExactly(second.toString(), first.toString());
        awaitNotifications(payee, 2);
        assertThat(log.getAll()).contains("Falha temporária")
                .doesNotContain("descartado", "insert into", "INSERT INTO")
                .doesNotContain(payer.toString(), payee.toString(), first.toString(), second.toString());
    }

    private void awaitInsertBlocked(boolean blocked) {
        // O Awaitility consulta em outra thread, portanto fora da transação aberta pelo teste
        Awaitility.await("gravação da notificação bloqueada: " + blocked)
                .pollInterval(Duration.ofMillis(50)).atMost(Duration.ofSeconds(9))
                .until(() -> jdbc.queryForObject("""
                        select count(*) from pg_stat_activity
                        where datname = current_database() and wait_event_type = 'Lock'
                          and query ilike 'insert into notification%'""", Long.class) == (blocked ? 1 : 0));
    }

    private static void assertItem(JsonNode item, String type, String transferId, long amountCents, String reason) {
        assertThat(item.get("type").asString()).isEqualTo(type);
        assertThat(item.get("amountCents").asLong()).isEqualTo(amountCents);
        if (transferId != null) {
            assertThat(item.get("transferId").asString()).isEqualTo(transferId);
        }
        assertThat(item.get("rejectionReason").isNull()).isEqualTo(reason == null);
        if (reason != null) {
            assertThat(item.get("rejectionReason").asString()).isEqualTo(reason);
        }
    }
}
