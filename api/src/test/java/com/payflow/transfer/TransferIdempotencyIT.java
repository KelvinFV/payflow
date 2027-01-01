package com.payflow.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** Repetição da chave, uma requisição de cada vez e várias ao mesmo tempo. */
class TransferIdempotencyIT extends TransferTestBase {

    private static final int SIMULTANEOUS = 20;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void repeatingCompletedReturnsTheSameBodyWithoutMovingMoney() {
        // Depois da primeira não sobra saldo: processar de novo daria erro
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        Response original = transfer(key, payer, payee, 1_000);
        assertCompleted(original);

        for (int i = 0; i < 3; i++) {
            assertSameResponse(transfer(key, payer, payee, 1_000), original);
        }

        assertRecorded(key, payer, payee, 1_000, "COMPLETED", null);
        assertAccount(payer, 0, 2);
        assertAccount(payee, 1_000, 1);
    }

    @Test
    void repeatingRejectedReturnsTheSameErrorEvenAfterDeposit() {
        UUID payer = accountWith(100);
        UUID payee = accountWith(0);
        String key = newKey();
        Response original = transfer(key, payer, payee, 500);
        assertProblem(original, 422, "INSUFFICIENT_BALANCE");
        deposit(payer, 10_000);

        assertSameResponse(transfer(key, payer, payee, 500), original);

        assertRecorded(key, payer, payee, 500, "REJECTED", "INSUFFICIENT_BALANCE");
        assertAccount(payer, 10_100, 2);
        // Com outra chave é uma transferência nova
        completed(payer, payee, 500);
    }

    @Test
    void repeatingDailyLimitRejectionReturnsTheSameErrorOnTheNextDay() {
        stayAwayFromMidnight();
        UUID payer = accountWith(2 * DAILY_LIMIT);
        UUID payee = accountWith(0);
        UUID first = completed(payer, payee, MAX_AMOUNT);
        UUID second = completed(payer, payee, MAX_AMOUNT);
        String key = newKey();
        Response original = transfer(key, payer, payee, 1);
        assertProblem(original, 422, "DAILY_LIMIT_EXCEEDED");
        for (UUID id : List.of(first, second)) {
            moveTo(id, startOfTodayInSaoPaulo().minus(1, ChronoUnit.HOURS));
        }

        assertSameResponse(transfer(key, payer, payee, 1), original);

        assertRecorded(key, payer, payee, 1, "REJECTED", "DAILY_LIMIT_EXCEEDED");
        completed(payer, payee, 1);
    }

    @ParameterizedTest
    @ValueSource(longs = {400, 5_000})
    void sameKeyWithAnotherBodyIsRefused(long amount) {
        // 400 é concluída e 5.000 é rejeitada: as duas ocupam a chave
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        UUID other = accountWith(1_000);
        String key = newKey();
        Response original = transfer(key, payer, payee, amount);
        long payerBalance = balance(payer);

        assertReused(transfer(key, payer, payee, amount + 1));
        assertReused(transfer(key, other, payee, amount));
        assertReused(transfer(key, payer, other, amount));
        assertReused(transfer(key, payee, payer, amount));
        // A chave é verificada antes de procurar as contas
        assertReused(transfer(key, payer, UUID.randomUUID(), amount));

        assertThat(recordedWithKey(key)).isEqualTo(1);
        assertThat(recordedFor(other)).isZero();
        assertThat(balance(payer)).isEqualTo(payerBalance);
        assertAccount(other, 1_000, 1);
        assertSameResponse(transfer(key, payer, payee, amount), original);
    }

    /** Vale o valor dos campos, não o texto enviado. */
    @Test
    void sameValuesWrittenInAnotherWayAreARepetition() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        Response original = transfer(key, payer, payee, 100);
        assertCompleted(original);
        String rewritten = """
                { "amountCents": 100, "payeeAccountId": "%s", "payerAccountId": "%s" }"""
                .formatted(payee.toString().toUpperCase(Locale.ROOT), payer.toString().toUpperCase(Locale.ROOT));

        assertSameResponse(transferRaw(key, rewritten), original);

        assertThat(recordedWithKey(key)).isEqualTo(1);
        assertAccount(payer, 900, 2);
        assertAccount(payee, 100, 1);
    }

    @Test
    void keysThatDifferOnlyInCaseAreDifferent() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        assertCompleted(transfer(key, payer, payee, 100));
        assertCompleted(transfer(key.toUpperCase(Locale.ROOT), payer, payee, 100));

        assertAccount(payer, 800, 3);
    }

    @Test
    void formatAndSameAccountAreCheckedBeforeTheUsedKey() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        assertCompleted(transfer(key, payer, payee, 100));

        assertProblem(transfer(key, payer, payee, 0), 400, "INVALID_REQUEST");
        assertProblem(transfer(key, payer, payer, 100), 422, "SAME_ACCOUNT");

        assertRecorded(key, payer, payee, 100, "COMPLETED", null);
    }

    @ParameterizedTest
    @ValueSource(longs = {100, 5_000})
    void simultaneousRepetitionsGetTheSameResponse(long amount) throws Exception {
        // Há saldo para repetir a de 100 várias vezes; a de 5.000 é rejeitada
        UUID payer = accountWith(4_000);
        UUID payee = accountWith(0);
        String key = newKey();
        boolean completes = amount == 100;
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < SIMULTANEOUS; i++) {
            requests.add(() -> transfer(key, payer, payee, amount));
        }

        List<Response> responses = sendTogether(requests);

        if (completes) {
            assertCompleted(responses.getFirst());
        } else {
            assertProblem(responses.getFirst(), 422, "INSUFFICIENT_BALANCE");
        }
        responses.forEach(response -> assertSameResponse(response, responses.getFirst()));
        assertThat(recordedWithKey(key)).isEqualTo(1);
        assertAccount(payer, completes ? 3_900 : 4_000, completes ? 2 : 1);
        assertAccount(payee, completes ? 100 : 0, completes ? 1 : 0);
    }

    @Test
    void simultaneousAmountsWithTheSameKeyCompleteOnlyOne() throws Exception {
        UUID payer = accountWith(100_000);
        UUID payee = accountWith(0);
        String key = newKey();
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < SIMULTANEOUS; i++) {
            long amount = 100 + i;
            requests.add(() -> transfer(key, payer, payee, amount));
        }

        Response winner = assertOnlyOneCompleted(sendTogether(requests));

        long moved = winner.json().get("amountCents").asLong();
        assertThat(recordedWithKey(key)).isEqualTo(1);
        assertAccount(payer, 100_000 - moved, 2);
        assertAccount(payee, moved, 1);
    }

    /** Sem nenhuma conta em comum, o bloqueio das contas não ajuda: só a chave única separa as requisições. */
    @Test
    void simultaneousPayersWithTheSameKeyCompleteOnlyOne() throws Exception {
        String key = newKey();
        List<UUID> payers = new ArrayList<>();
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < SIMULTANEOUS; i++) {
            UUID payer = accountWith(1_000);
            UUID payee = accountWith(0);
            payers.add(payer);
            requests.add(() -> transfer(key, payer, payee, 100));
        }

        Response winner = assertOnlyOneCompleted(sendTogether(requests));

        assertThat(recordedWithKey(key)).isEqualTo(1);
        for (UUID payer : payers) {
            boolean won = payer.toString().equals(winner.json().get("payerAccountId").asString());
            assertAccount(payer, won ? 900 : 1_000, won ? 2 : 1);
        }
    }

    /**
     * Força a corrida: a consulta prévia não vê a chave, que ainda está sem commit, e só o índice
     * único barra a segunda transferência. A api precisa responder como em uma repetição comum.
     */
    @ParameterizedTest
    @ValueSource(longs = {500, 501})
    void keyTakenAfterTheCheckIsHandledAsRepetition(long amount) throws Exception {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = WITHOUT_EVENT + UUID.randomUUID();
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<Response> request = transaction.execute(status -> {
                jdbc.update("""
                        insert into transfer (id, idempotency_key, payer_account_id, payee_account_id,
                            amount_cents, status, rejection_reason, movement_id, created_at)
                        values (?, ?, ?, ?, 500, 'REJECTED', 'INSUFFICIENT_BALANCE', null, now())""",
                        UUID.randomUUID(), key, payer, payee);
                Future<Response> second = pool.submit(() -> transfer(key, payer, payee, amount));
                awaitRequestBlockedByDatabase();
                return second;
            });

            assertProblem(request.get(60, TimeUnit.SECONDS), 422,
                    amount == 500 ? "INSUFFICIENT_BALANCE" : "IDEMPOTENCY_KEY_REUSED");
        }

        assertRecorded(key, payer, payee, 500, "REJECTED", "INSUFFICIENT_BALANCE");
        // A linha foi gravada pelo teste; quem perdeu a corrida não pode ter gravado evento
        assertThat(eventsFor(payer)).isEmpty();
        assertAccount(payer, 1_000, 1);
        assertAccount(payee, 0, 0);
    }

    private void awaitRequestBlockedByDatabase() {
        // O Awaitility consulta em outra thread, portanto fora da transação aberta pelo teste
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where datname = current_database() and wait_event_type = 'Lock'""", Long.class) == 1);
    }

    private static void assertReused(Response response) {
        assertProblem(response, 422, "IDEMPOTENCY_KEY_REUSED");
    }

    private static Response assertOnlyOneCompleted(List<Response> responses) {
        List<Response> completed = responses.stream().filter(r -> r.status() == 201).toList();
        responses.stream().filter(r -> r.status() != 201).forEach(TransferIdempotencyIT::assertReused);
        assertThat(completed).hasSize(1);
        assertCompleted(completed.getFirst());
        return completed.getFirst();
    }
}
