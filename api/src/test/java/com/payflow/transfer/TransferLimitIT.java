package com.payflow.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Limite por transferência e limite diário do pagador. */
class TransferLimitIT extends TransferTestBase {

    private static final long PLENTY = 5 * DAILY_LIMIT;

    @BeforeEach
    void keepTheWholeTestInOneDay() {
        stayAwayFromMidnight();
    }

    @Test
    void acceptsTheExactTransferLimitAndRejectsOneCentMore() {
        UUID payer = accountWith(PLENTY);
        UUID payee = accountWith(0);
        String key = newKey();

        assertProblem(transfer(key, payer, payee, MAX_AMOUNT + 1), 422, "TRANSFER_LIMIT_EXCEEDED");
        assertRecorded(key, payer, payee, MAX_AMOUNT + 1, "REJECTED", "TRANSFER_LIMIT_EXCEEDED");
        assertAccount(payer, PLENTY, 1);
        assertAccount(payee, 0, 0);

        completed(payer, payee, MAX_AMOUNT);
        assertAccount(payer, PLENTY - MAX_AMOUNT, 2);
    }

    @Test
    void acceptsTheExactDailyLimitAndRejectsOneCentMore() {
        UUID payer = accountWith(PLENTY);
        UUID payee = accountWith(0);
        completed(payer, payee, MAX_AMOUNT);
        completed(payer, payee, MAX_AMOUNT - 1);
        String key = newKey();

        assertProblem(transfer(key, payer, payee, 2), 422, "DAILY_LIMIT_EXCEEDED");
        assertRecorded(key, payer, payee, 2, "REJECTED", "DAILY_LIMIT_EXCEEDED");
        assertAccount(payer, PLENTY - DAILY_LIMIT + 1, 3);

        completed(payer, payee, 1);
        assertProblem(transfer(payer, payee, 1), 422, "DAILY_LIMIT_EXCEEDED");
        assertAccount(payer, PLENTY - DAILY_LIMIT, 4);
        assertAccount(payee, DAILY_LIMIT, 3);
    }

    @Test
    void rejectedTransfersDoNotCount() {
        UUID payer = accountWith(MAX_AMOUNT);
        UUID payee = accountWith(0);
        completed(payer, payee, MAX_AMOUNT);
        assertProblem(transfer(payer, payee, MAX_AMOUNT), 422, "INSUFFICIENT_BALANCE");
        assertProblem(transfer(payer, payee, MAX_AMOUNT + 1), 422, "TRANSFER_LIMIT_EXCEEDED");
        deposit(payer, MAX_AMOUNT);

        // Só cabe se a soma do dia ainda for de uma transferência
        completed(payer, payee, MAX_AMOUNT);

        assertThat(balance(payer)).isZero();
    }

    @Test
    void receivedTransfersDoNotCount() {
        UUID account = accountWith(0);
        UUID other = accountWith(PLENTY);
        completed(other, account, MAX_AMOUNT);
        completed(other, account, MAX_AMOUNT);

        completed(account, other, MAX_AMOUNT);
        completed(account, other, MAX_AMOUNT);

        assertThat(balance(account)).isZero();
    }

    @Test
    void limitBelongsToEachPayer() {
        UUID first = accountWith(PLENTY);
        UUID second = accountWith(PLENTY);
        UUID payee = accountWith(0);
        completed(first, payee, MAX_AMOUNT);
        completed(first, payee, MAX_AMOUNT);
        assertProblem(transfer(first, payee, 1), 422, "DAILY_LIMIT_EXCEEDED");
        // Trocar de recebedor não abre espaço
        assertProblem(transfer(first, second, 1), 422, "DAILY_LIMIT_EXCEEDED");

        completed(second, payee, MAX_AMOUNT);
        completed(second, payee, MAX_AMOUNT);

        assertThat(balance(payee)).isEqualTo(2 * DAILY_LIMIT);
    }

    /** Os dois instantes ficam do mesmo lado da meia-noite UTC, então contar o dia em UTC falha aqui. */
    @Test
    void dayStartsAtMidnightInSaoPaulo() {
        UUID payer = accountWith(PLENTY);
        UUID payee = accountWith(0);
        UUID earlier = completed(payer, payee, MAX_AMOUNT);
        completed(payer, payee, MAX_AMOUNT);
        Instant midnight = startOfTodayInSaoPaulo();

        moveTo(earlier, midnight);
        assertProblem(transfer(payer, payee, 1), 422, "DAILY_LIMIT_EXCEEDED");

        // O PostgreSQL guarda microssegundos: é o último instante de ontem
        moveTo(earlier, midnight.minus(1, ChronoUnit.MICROS));
        completed(payer, payee, MAX_AMOUNT);
        assertProblem(transfer(payer, payee, 1), 422, "DAILY_LIMIT_EXCEEDED");
    }

    @Test
    void dailyLimitIsCheckedBeforeTheBalance() {
        UUID payer = accountWith(DAILY_LIMIT);
        UUID payee = accountWith(0);
        completed(payer, payee, MAX_AMOUNT);
        completed(payer, payee, MAX_AMOUNT);

        assertProblem(transfer(payer, payee, 1), 422, "DAILY_LIMIT_EXCEEDED");
    }
}
