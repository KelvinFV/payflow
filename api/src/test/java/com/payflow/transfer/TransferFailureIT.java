package com.payflow.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** Falhas internas no meio da transferência: nada fica gravado e a chave continua livre. */
class TransferFailureIT extends TransferTestBase {

    @Autowired
    private TransactionTemplate transaction;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void givesUpWhenAnAccountStaysLocked(boolean lockPayer) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            transaction.executeWithoutResult(status -> {
                jdbc.queryForObject("select id from account where id = ? for no key update",
                        UUID.class, lockPayer ? payer : payee);
                long start = System.nanoTime();

                // Se passar do teto, a exceção desfaz a transação e solta o bloqueio
                Response response = CompletableFuture
                        .supplyAsync(() -> transfer(key, payer, payee, 100), pool)
                        .orTimeout(20, TimeUnit.SECONDS)
                        .join();

                assertProblem(response, 500, "INTERNAL_ERROR");
                // O prazo é de 5 s: desistir muito antes recusaria transferências em uma disputa comum
                assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThan(Duration.ofSeconds(3));
            });
        }

        assertThat(recordedWithKey(key)).isZero();
        assertThat(eventsFor(payer)).isEmpty();
        assertAccount(payer, 1_000, 1);
        assertAccount(payee, 0, 0);

        assertCompleted(transfer(key, payer, payee, 100));
        assertAccount(payer, 900, 2);
    }

    /**
     * Um saldo desses não cabe no livro-razão de verdade, porque a SYSTEM também estouraria. Por isso
     * ele é escrito direto na conta e volta ao valor certo antes das conferências da base.
     */
    @Test
    void creditThatOverflowsUndoesTheDebit() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        long almostFull = Long.MAX_VALUE - 99;
        setStoredBalance(payee, almostFull);
        try {
            assertProblem(transfer(key, payer, payee, 100), 500, "INTERNAL_ERROR");

            assertThat(recordedWithKey(key)).isZero();
            assertThat(eventsFor(payer)).isEmpty();
            assertAccount(payer, 1_000, 1);
            assertAccount(payee, almostFull, 0);
        } finally {
            setStoredBalance(payee, 0);
        }

        assertCompleted(transfer(key, payer, payee, 100));
        assertAccount(payer, 900, 2);
        assertAccount(payee, 100, 1);
    }

    /** O gatilho falha depois de o evento ser gravado, que é o último passo da transferência. */
    @ParameterizedTest
    @ValueSource(longs = {100, 5_000})
    void failureWhenSavingTheEventUndoesTheTransfer(long amount) {
        // 100 seria concluída e 5.000 seria rejeitada
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        jdbc.execute("""
                create function test_only_fail_event() returns trigger language plpgsql as
                $$ begin raise exception 'falha provocada pelo teste'; end; $$""");
        try {
            jdbc.execute("""
                    create trigger test_only_fail_event after insert on outbox_event
                    for each row execute function test_only_fail_event()""");

            assertProblem(transfer(key, payer, payee, amount), 500, "INTERNAL_ERROR");
        } finally {
            jdbc.execute("drop trigger if exists test_only_fail_event on outbox_event");
            jdbc.execute("drop function test_only_fail_event()");
        }

        assertThat(recordedWithKey(key)).isZero();
        assertThat(eventsFor(payer)).isEmpty();
        assertAccount(payer, 1_000, 1);
        assertAccount(payee, 0, 0);

        transfer(key, payer, payee, amount);
        assertThat(recordedWithKey(key)).isEqualTo(1);
        assertThat(eventsFor(payer)).hasSize(1);
    }

    private void setStoredBalance(UUID account, long balanceCents) {
        assertThat(jdbc.update("update account set balance_cents = ? where id = ?", balanceCents, account))
                .isEqualTo(1);
    }
}
