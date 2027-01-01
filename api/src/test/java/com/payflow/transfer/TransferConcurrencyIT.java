package com.payflow.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Cinquenta transferências simultâneas por HTTP. O saldo contra os lançamentos é conferido na base. */
class TransferConcurrencyIT extends TransferTestBase {

    private static final int TRANSFERS = 50;

    @Test
    void oppositeTransfersKeepTheTotalAndNeverOverdraw() throws Exception {
        List<UUID> circle = List.of(
                accountWith(1_000), accountWith(1_000), accountWith(1_000), accountWith(1_000));
        // Só paga e tem saldo para 3 das suas 10, então sempre há rejeitadas, em qualquer ordem
        UUID onlyPays = accountWith(1_000);
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < TRANSFERS; i++) {
            UUID payer;
            UUID payee;
            long amount;
            if (i % 5 == 4) {
                payer = onlyPays;
                payee = circle.get(i / 5 % 4);
                amount = 300;
            } else {
                // Pares seguidos usam as mesmas contas em sentidos opostos
                int pair = i / 5 * 2 + i % 5 / 2;
                UUID one = circle.get(pair % 4);
                UUID other = circle.get((pair + 1 + pair / 4 % 2) % 4);
                boolean forward = i % 5 % 2 == 0;
                payer = forward ? one : other;
                payee = forward ? other : one;
                amount = 400 + 10L * i;
            }
            requests.add(() -> transfer(payer, payee, amount));
        }

        List<Response> responses = sendTogether(requests);

        Map<UUID, Long> expected = new HashMap<>();
        circle.forEach(account -> expected.put(account, 1_000L));
        expected.put(onlyPays, 1_000L);
        for (Response response : responses) {
            if (response.status() == 201) {
                JsonNode json = response.json();
                long amount = json.get("amountCents").asLong();
                expected.merge(UUID.fromString(json.get("payerAccountId").asString()), -amount, Long::sum);
                expected.merge(UUID.fromString(json.get("payeeAccountId").asString()), amount, Long::sum);
            } else {
                // Deadlock ou falta de conexão apareceriam como 500
                assertProblem(response, 422, "INSUFFICIENT_BALANCE");
            }
        }
        long total = 0;
        for (UUID account : expected.keySet()) {
            long balance = balance(account);
            assertThat(balance).isNotNegative().isEqualTo(expected.get(account)).isEqualTo(entriesSum(account));
            total += balance;
        }
        assertThat(total).isEqualTo(5_000);
        assertThat(balance(onlyPays)).isEqualTo(100);
        assertThat(recordedAs("COMPLETED", expected.keySet().stream().toList()))
                .isEqualTo(responses.stream().filter(r -> r.status() == 201).count());
        assertThat(recordedAs("REJECTED", expected.keySet().stream().toList()))
                .isEqualTo(responses.stream().filter(r -> r.status() == 422).count());
    }

    /** O depósito bloqueia também a SYSTEM, que as transferências não usam. */
    @Test
    void depositsAndTransfersInTheSameAccountsDoNotDeadlockOrLoseMoney() throws Exception {
        UUID first = accountWith(10_000);
        UUID second = accountWith(10_000);
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < TRANSFERS / 2; i++) {
            UUID one = i % 2 == 0 ? first : second;
            UUID other = i % 2 == 0 ? second : first;
            long amount = i % 2 == 0 ? 100 : 30;
            requests.add(() -> transfer(one, other, amount));
            requests.add(() -> {
                // Uma falha no depósito chega ao teste pelo Future
                deposit(one, 7);
                return null;
            });
        }

        List<Response> responses = sendTogether(requests);

        // Há saldo para todas em qualquer ordem, então nenhuma pode falhar
        assertThat(responses.stream().filter(Objects::nonNull)).hasSize(TRANSFERS / 2)
                .allSatisfy(response -> assertCompleted(response));
        // 13 de ida e 12 de volta, com 13 depósitos na primeira conta e 12 na segunda
        assertThat(balance(first)).isEqualTo(10_000 - 13 * 100 + 12 * 30 + 13 * 7).isEqualTo(entriesSum(first));
        assertThat(balance(second)).isEqualTo(10_000 + 13 * 100 - 12 * 30 + 12 * 7).isEqualTo(entriesSum(second));
    }

    @Test
    void simultaneousTransfersNeverPassTheDailyLimit() throws Exception {
        stayAwayFromMidnight();
        long initial = 10 * DAILY_LIMIT;
        UUID payer = accountWith(initial);
        List<UUID> payees = List.of(accountWith(0), accountWith(0), accountWith(0));
        // Sobram 600.000 no dia, que dão para exatamente 6 das 50
        completed(payer, payees.getFirst(), 400_000);
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < TRANSFERS; i++) {
            UUID payee = payees.get(i % payees.size());
            requests.add(() -> transfer(payer, payee, 100_000));
        }

        List<Response> responses = sendTogether(requests);

        responses.stream().filter(r -> r.status() != 201)
                .forEach(r -> assertProblem(r, 422, "DAILY_LIMIT_EXCEEDED"));
        assertThat(responses.stream().filter(r -> r.status() == 201)).hasSize(6);
        assertThat(balance(payer)).isEqualTo(initial - DAILY_LIMIT).isEqualTo(entriesSum(payer));
        assertThat(payees.stream().mapToLong(this::balance).sum()).isEqualTo(DAILY_LIMIT);
    }

    private long entriesSum(UUID account) {
        return jdbc.queryForObject(
                "select coalesce(sum(amount_cents), 0) from ledger_entry where account_id = ?", Long.class, account);
    }

    private long recordedAs(String status, List<UUID> payers) {
        return payers.stream().mapToLong(payer -> jdbc.queryForObject(
                "select count(*) from transfer where payer_account_id = ? and status = ?",
                Long.class, payer, status)).sum();
    }
}
