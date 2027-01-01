package com.payflow.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.payflow.account.Account;
import com.payflow.shared.ApiException;
import com.payflow.support.IntegrationTest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class LedgerIT extends IntegrationTest {

    /** Valor que só os testes de falha provocada usam. */
    private static final long FAILING_AMOUNT = 424_242;

    @Autowired
    private LedgerService ledger;

    @Autowired
    private TransactionTemplate transaction;

    /** Vale para todas as contas, inclusive a SYSTEM, depois de qualquer teste desta classe. */
    @AfterEach
    void booksAreBalanced() {
        assertThat(jdbc.queryForList("""
                select a.id from account a left join ledger_entry e on e.account_id = a.id
                group by a.id, a.balance_cents
                having a.balance_cents <> coalesce(sum(e.amount_cents), 0)""")).isEmpty();
        assertThat(jdbc.queryForList("""
                select movement_id from ledger_entry group by movement_id
                having count(*) <> 2 or sum(amount_cents) <> 0""")).isEmpty();
        assertThat(jdbc.queryForObject("select sum(balance_cents) from account", Long.class)).isZero();
        assertThat(jdbc.queryForObject(
                "select count(*) from account where type <> 'SYSTEM' and balance_cents < 0", Long.class)).isZero();
    }

    @Test
    void depositCreatesDebitAndCreditThatSumZero() {
        UUID account = newAccount();
        long systemBefore = storedBalance(Account.SYSTEM_ID);

        UUID movement = deposit(account, 12_345);

        List<Map<String, Object>> entries = jdbc.queryForList(
                "select account_id, amount_cents, type from ledger_entry where movement_id = ? order by amount_cents",
                movement);
        assertThat(entries).containsExactly(
                Map.of("account_id", Account.SYSTEM_ID, "amount_cents", -12_345L, "type", "DEPOSIT"),
                Map.of("account_id", account, "amount_cents", 12_345L, "type", "DEPOSIT"));
        assertThat(apiBalance(account)).isEqualTo(12_345);
        assertThat(storedBalance(Account.SYSTEM_ID)).isEqualTo(systemBefore - 12_345);
    }

    @Test
    void statementGoesFromNewestToOldestInPages() {
        UUID account = newAccount();
        for (long amount = 1; amount <= 5; amount++) {
            deposit(account, amount);
        }

        assertThat(amounts(statement(account, "?page=0&size=2"))).containsExactly(5L, 4L);
        assertThat(amounts(statement(account, "?page=1&size=2"))).containsExactly(3L, 2L);
        assertThat(amounts(statement(account, "?page=2&size=2"))).containsExactly(1L);
        assertThat(amounts(statement(account, "?page=3&size=2"))).isEmpty();

        JsonNode page = statement(account, "?page=1&size=2");
        assertThat(page.get("page").asInt()).isEqualTo(1);
        assertThat(page.get("size").asInt()).isEqualTo(2);
        assertThat(page.get("totalItems").asLong()).isEqualTo(5);
        JsonNode item = page.get("items").get(0);
        assertThat(item.propertyNames()).containsExactlyInAnyOrder(
                "id", "type", "amountCents", "counterpartyName", "createdAt");
        assertThat(item.get("type").asString()).isEqualTo("DEPOSIT");
        assertThat(item.get("createdAt").asString()).endsWith("Z");
        assertThat(Instant.parse(item.get("createdAt").asString())).isBeforeOrEqualTo(Instant.now());
    }

    /** Vale o tipo do movimento: um DEPOSIT não mostra a outra conta nem quando ela é de um cliente. */
    @Test
    void depositBetweenCustomersHasNoCounterpartyName() {
        UUID debtor = newAccount();
        UUID creditor = newAccount();
        deposit(debtor, 100);
        ledger.post(MovementType.DEPOSIT, debtor, creditor, 40);

        assertThat(amounts(statement(debtor, ""))).containsExactly(-40L, 100L);
        assertThat(amounts(statement(creditor, ""))).containsExactly(40L);
        for (UUID account : List.of(debtor, creditor)) {
            assertThat(statement(account, "").get("items").valueStream()).allSatisfy(item -> {
                assertThat(item.has("counterpartyName")).isTrue();
                assertThat(item.get("counterpartyName").isNull()).isTrue();
            });
        }
    }

    @Test
    void statementUsesDefaultPageAndStartsEmpty() {
        JsonNode page = statement(newAccount(), "");

        assertThat(page.get("items").isArray()).isTrue();
        assertThat(page.get("items")).isEmpty();
        assertThat(page.get("page").asInt()).isZero();
        assertThat(page.get("size").asInt()).isEqualTo(20);
        assertThat(page.get("totalItems").asLong()).isZero();
    }

    @Test
    void serviceRefusesNegativeCustomerBalance() {
        UUID debtor = newAccount();
        UUID creditor = newAccount();
        deposit(debtor, 100);

        assertThatThrownBy(() -> ledger.post(MovementType.DEPOSIT, debtor, creditor, 101))
                .isInstanceOf(IllegalStateException.class);

        assertUntouched(debtor, 100, 1);
        assertUntouched(creditor, 0, 0);
        // Gastar exatamente o saldo é permitido
        ledger.post(MovementType.DEPOSIT, debtor, creditor, 100);
        assertThat(apiBalance(debtor)).isZero();
        assertThat(apiBalance(creditor)).isEqualTo(100);
    }

    @Test
    void databaseRefusesNegativeCustomerBalance() {
        UUID account = newAccount();

        assertThatThrownBy(() -> jdbc.update("update account set balance_cents = -1 where id = ?", account))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("account_balance_check");

        assertUntouched(account, 0, 0);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    void refusesNonPositiveAmount(long amount) {
        UUID account = newAccount();

        assertThatThrownBy(() -> deposit(account, amount)).isInstanceOf(IllegalArgumentException.class);

        assertUntouched(account, 0, 0);
    }

    @Test
    void refusesSameOrUnknownAccount() {
        UUID account = newAccount();
        deposit(account, 100);

        assertThatThrownBy(() -> ledger.post(MovementType.DEPOSIT, account, account, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ledger.post(MovementType.DEPOSIT, account, UUID.randomUUID(), 10))
                .isInstanceOf(ApiException.class);

        assertUntouched(account, 100, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "update ledger_entry set amount_cents = amount_cents + 1 where account_id = ?",
        "delete from ledger_entry where account_id = ?"
    })
    void entriesCannotBeChanged(String sql) {
        UUID account = newAccount();
        deposit(account, 100);

        assertThatThrownBy(() -> jdbc.update(sql, account))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");

        assertUntouched(account, 100, 1);
    }

    /** Um gatilho temporário faz o banco falhar no meio do movimento, antes ou depois dos lançamentos. */
    @ParameterizedTest
    @ValueSource(strings = {
        "before insert on ledger_entry for each row when (new.amount_cents = 424242)",
        "before update on account for each row when (new.balance_cents = 424242)"
    })
    void failureInTheMiddleSavesNothing(String failurePoint) {
        UUID account = newAccount();
        long systemBefore = storedBalance(Account.SYSTEM_ID);
        String table = failurePoint.contains("on account") ? "account" : "ledger_entry";
        jdbc.execute("""
                create function test_only_fail() returns trigger language plpgsql as
                $$ begin raise exception 'falha provocada pelo teste'; end; $$""");
        try {
            jdbc.execute("create trigger test_only_fail " + failurePoint
                    + " execute function test_only_fail()");

            assertThatThrownBy(() -> deposit(account, FAILING_AMOUNT))
                    .hasStackTraceContaining("falha provocada pelo teste");
        } finally {
            jdbc.execute("drop trigger if exists test_only_fail on " + table);
            jdbc.execute("drop function test_only_fail()");
        }

        assertUntouched(account, 0, 0);
        assertThat(storedBalance(Account.SYSTEM_ID)).isEqualTo(systemBefore);
    }

    @Test
    void callerFailureUndoesTheMovement() {
        UUID account = newAccount();
        long systemBefore = storedBalance(Account.SYSTEM_ID);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            deposit(account, 500);
            throw new IllegalStateException("falha depois do movimento");
        })).hasMessage("falha depois do movimento");

        assertUntouched(account, 0, 0);
        assertThat(storedBalance(Account.SYSTEM_ID)).isEqualTo(systemBefore);
    }

    @Test
    void oppositeSimultaneousMovementsNeitherDeadlockNorLoseMoney() throws Exception {
        UUID first = newAccount();
        UUID second = newAccount();
        deposit(first, 10_000);
        deposit(second, 10_000);

        // Há saldo para todas em qualquer ordem, então nenhuma pode falhar
        int refused = runTogether(50, i -> i % 2 == 0
                ? ledger.post(MovementType.DEPOSIT, first, second, 100)
                : ledger.post(MovementType.DEPOSIT, second, first, 30));

        assertThat(refused).isZero();
        assertThat(apiBalance(first)).isEqualTo(10_000 - 25 * 100 + 25 * 30);
        assertThat(apiBalance(second)).isEqualTo(10_000 + 25 * 100 - 25 * 30);
    }

    @Test
    void simultaneousMovementsNeverOverdraw() throws Exception {
        UUID debtor = newAccount();
        UUID creditor = newAccount();
        deposit(debtor, 1_000);

        int refused = runTogether(50, i -> ledger.post(MovementType.DEPOSIT, debtor, creditor, 100));

        assertThat(refused).isEqualTo(40);
        assertThat(apiBalance(debtor)).isZero();
        assertThat(apiBalance(creditor)).isEqualTo(1_000);
    }

    private interface Movement {
        UUID post(int index);
    }

    /** Solta todos os movimentos juntos e devolve quantos foram recusados por falta de saldo. */
    private static int runTogether(int count, Movement movement) throws Exception {
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UUID>> futures = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(count);
        try {
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return movement.post(index);
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            int refused = 0;
            for (Future<UUID> future : futures) {
                try {
                    future.get(90, TimeUnit.SECONDS);
                } catch (ExecutionException e) {
                    // Deadlock ou falta de conexão chegariam com outro tipo e quebram o teste
                    assertThat(e.getCause()).isExactlyInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("saldo negativo");
                    refused++;
                }
            }
            return refused;
        } finally {
            pool.shutdownNow();
        }
    }

    private UUID deposit(UUID account, long amountCents) {
        return ledger.post(MovementType.DEPOSIT, Account.SYSTEM_ID, account, amountCents);
    }

    private void assertUntouched(UUID account, long balance, long entries) {
        assertThat(apiBalance(account)).isEqualTo(balance);
        assertThat(statement(account, "").get("totalItems").asLong()).isEqualTo(entries);
    }

    private long apiBalance(UUID account) {
        return get("/accounts/" + account).json().get("balanceCents").asLong();
    }

    private long storedBalance(UUID account) {
        return jdbc.queryForObject("select balance_cents from account where id = ?", Long.class, account);
    }

    private JsonNode statement(UUID account, String query) {
        Response response = get("/accounts/" + account + "/statement" + query);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.json();
    }

    private static List<Long> amounts(JsonNode page) {
        List<Long> amounts = new ArrayList<>();
        page.get("items").forEach(item -> amounts.add(item.get("amountCents").asLong()));
        return amounts;
    }
}
