package com.payflow.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.account.Account;
import com.payflow.ledger.LedgerService;
import com.payflow.ledger.MovementType;
import com.payflow.support.IntegrationTest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** Apoio dos testes de transferência. Cada teste cria as próprias contas e chaves. */
public abstract class TransferTestBase extends IntegrationTest {

    /** Prefixo da chave das transferências que um teste grava direto no banco, portanto sem evento. */
    protected static final String WITHOUT_EVENT = "direto-no-banco-";

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    @Autowired
    private LedgerService ledger;

    /** Vale para tudo o que está no banco, depois de qualquer teste de transferência. */
    @AfterEach
    void transfersMatchTheLedger() {
        assertThat(jdbc.queryForList("""
                select t.id, t.status, t.rejection_reason, t.movement_id
                from transfer t left join ledger_entry e on e.movement_id = t.movement_id
                group by t.id
                having t.status not in ('COMPLETED', 'REJECTED')
                    or (t.status = 'REJECTED' and (t.movement_id is not null or t.rejection_reason is null))
                    or (t.status = 'COMPLETED' and (
                        t.rejection_reason is not null
                        or count(e.id) <> 2
                        or sum(e.amount_cents) <> 0
                        or count(*) filter (where e.type = 'TRANSFER'
                            and e.account_id = t.payer_account_id and e.amount_cents = -t.amount_cents) <> 1
                        or count(*) filter (where e.type = 'TRANSFER'
                            and e.account_id = t.payee_account_id and e.amount_cents = t.amount_cents) <> 1))"""))
                .as("transferências que não batem com os lançamentos").isEmpty();
        assertThat(jdbc.queryForList("""
                select e.movement_id from ledger_entry e
                where e.type = 'TRANSFER'
                  and (select count(*) from transfer t where t.movement_id = e.movement_id) <> 1"""))
                .as("lançamentos sem exatamente uma transferência").isEmpty();
        assertThat(jdbc.queryForList("""
                select a.id from account a left join ledger_entry e on e.account_id = a.id
                group by a.id
                having a.balance_cents <> coalesce(sum(e.amount_cents), 0)
                    or (a.type <> 'SYSTEM' and a.balance_cents < 0)"""))
                .as("contas com saldo negativo ou diferente dos lançamentos").isEmpty();
    }

    /** Cada transferência gravada tem exatamente um evento, com os mesmos dados, e não há evento sem ela. */
    @AfterEach
    void eventsMatchTheTransfers() {
        assertThat(jdbc.queryForList("""
                select t.id from transfer t
                left join (select *, payload::jsonb as body from outbox_event) e
                    on (e.body ->> 'transferId')::uuid = t.id
                where t.idempotency_key not like ? || '%'
                group by t.id
                having count(e.id) <> 1
                    or count(*) filter (where
                        e.type = case t.status when 'COMPLETED' then 'transfer.completed' else 'transfer.rejected' end
                        and e.event_key = t.payer_account_id::text
                        and e.body ->> 'type' = e.type
                        and e.body ->> 'eventId' = e.id::text
                        and e.body ->> 'payerAccountId' = t.payer_account_id::text
                        and e.body ->> 'payeeAccountId' = t.payee_account_id::text
                        and (e.body ->> 'amountCents')::bigint = t.amount_cents
                        and e.body ->> 'rejectionReason' is not distinct from t.rejection_reason) <> 1""",
                WITHOUT_EVENT))
                .as("transferências sem exatamente um evento igual a elas").isEmpty();
        assertThat(jdbc.queryForList("""
                select e.id from outbox_event e
                where not exists (select 1 from transfer t
                    where t.id = (e.payload::jsonb ->> 'transferId')::uuid
                      and t.idempotency_key not like ? || '%')""", WITHOUT_EVENT))
                .as("eventos sem transferência").isEmpty();
    }

    /** Eventos gravados em que a conta é pagadora ou recebedora, na ordem de envio. */
    protected List<Map<String, Object>> eventsFor(UUID account) {
        return jdbc.queryForList("""
                select id, type, event_key, payload, created_at, sent_at from outbox_event
                where ? in (payload::jsonb ->> 'payerAccountId', payload::jsonb ->> 'payeeAccountId')
                order by sequence""", account.toString());
    }

    protected static String newKey() {
        return "teste-" + UUID.randomUUID();
    }

    protected UUID accountWith(long balanceCents) {
        UUID account = newAccount();
        if (balanceCents > 0) {
            deposit(account, balanceCents);
        }
        return account;
    }

    protected void deposit(UUID account, long amountCents) {
        ledger.post(MovementType.DEPOSIT, Account.SYSTEM_ID, account, amountCents);
    }

    protected static String body(Object payer, Object payee, long amountCents) {
        return """
                {"payerAccountId":"%s","payeeAccountId":"%s","amountCents":%d}"""
                .formatted(payer, payee, amountCents);
    }

    protected Response transfer(String key, Object payer, Object payee, long amountCents) {
        return transferRaw(key, body(payer, payee, amountCents));
    }

    protected Response transfer(Object payer, Object payee, long amountCents) {
        return transfer(newKey(), payer, payee, amountCents);
    }

    protected Response transferRaw(String key, String body) {
        return postRaw("/transfers", body, Map.of("Idempotency-Key", key));
    }

    /** Transfere, exige sucesso e devolve o id. */
    protected UUID completed(Object payer, Object payee, long amountCents) {
        Response response = transfer(payer, payee, amountCents);
        assertCompleted(response);
        return UUID.fromString(response.json().get("id").asString());
    }

    protected static void assertCompleted(Response response) {
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        assertThat(response.json().path("status").asString()).isEqualTo("COMPLETED");
    }

    protected static void assertSameResponse(Response actual, Response expected) {
        assertThat(actual.status()).as(actual.body()).isEqualTo(expected.status());
        assertThat(actual.contentType()).isEqualTo(expected.contentType());
        assertThat(actual.json()).isEqualTo(expected.json());
    }

    /** Confere a única linha gravada com a chave. Os lançamentos ficam com o transfersMatchTheLedger. */
    protected void assertRecorded(
            String key, UUID payer, UUID payee, long amountCents, String status, String reason) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select payer_account_id, payee_account_id, amount_cents, status, rejection_reason
                from transfer where idempotency_key = ?""", key);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst())
                .containsEntry("payer_account_id", payer)
                .containsEntry("payee_account_id", payee)
                .containsEntry("amount_cents", amountCents)
                .containsEntry("status", status)
                .containsEntry("rejection_reason", reason);
    }

    protected long recordedWithKey(String key) {
        return jdbc.queryForObject(
                "select count(*) from transfer where idempotency_key = ?", Long.class, key);
    }

    protected long recordedFor(UUID account) {
        return jdbc.queryForObject(
                "select count(*) from transfer where payer_account_id = ? or payee_account_id = ?",
                Long.class, account, account);
    }

    protected long balance(UUID account) {
        return get("/accounts/" + account).json().get("balanceCents").asLong();
    }

    protected JsonNode statement(UUID account) {
        Response response = get("/accounts/" + account + "/statement?size=100");
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.json();
    }

    protected void assertAccount(UUID account, long balanceCents, long entries) {
        assertThat(balance(account)).isEqualTo(balanceCents);
        assertThat(statement(account).get("totalItems").asLong()).isEqualTo(entries);
    }

    protected static Instant startOfTodayInSaoPaulo() {
        return ZonedDateTime.now(SAO_PAULO).toLocalDate().atStartOfDay(SAO_PAULO).toInstant();
    }

    protected void moveTo(UUID transferId, Instant createdAt) {
        assertThat(jdbc.update("update transfer set created_at = ? where id = ?",
                createdAt.atOffset(ZoneOffset.UTC), transferId)).isEqualTo(1);
    }

    /**
     * Se o dia virasse no meio do teste, as transferências já feitas sairiam da soma diária. Perto
     * da meia-noite, espera ela passar; a folga também cobre a diferença de relógio do contêiner.
     */
    protected static void stayAwayFromMidnight() {
        Awaitility.await("virada do dia em São Paulo")
                .pollDelay(Duration.ZERO)
                .pollInterval(Duration.ofSeconds(1))
                .atMost(Duration.ofMinutes(4))
                .until(() -> {
                    ZonedDateTime now = ZonedDateTime.now(SAO_PAULO);
                    ZonedDateTime today = now.toLocalDate().atStartOfDay(SAO_PAULO);
                    ZonedDateTime tomorrow = now.toLocalDate().plusDays(1).atStartOfDay(SAO_PAULO);
                    return Duration.between(today, now).toSeconds() >= 10
                            && Duration.between(now, tomorrow).toMinutes() >= 3;
                });
    }

    /** Solta todas as requisições juntas e devolve as respostas na mesma ordem. */
    protected static List<Response> sendTogether(List<Callable<Response>> requests) throws Exception {
        CountDownLatch ready = new CountDownLatch(requests.size());
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<Response>> futures = new ArrayList<>();
            for (Callable<Response> request : requests) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return request.call();
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            // O prazo vale para o conjunto, não para cada resposta
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
            List<Response> responses = new ArrayList<>();
            for (Future<Response> future : futures) {
                responses.add(future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }
}
