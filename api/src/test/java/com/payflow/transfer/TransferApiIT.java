package com.payflow.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** Transferência concluída, saldo insuficiente e validação da requisição. */
class TransferApiIT extends TransferTestBase {

    private static final long MAX_ACCEPTED_AMOUNT = 100_000_000_000L;

    @Test
    void completedTransferReturnsContractFields() {
        UUID payer = accountWith(10_000);
        UUID payee = accountWith(0);
        String key = newKey();
        Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        Response response = transfer(key, payer, payee, 2_500);

        assertCompleted(response);
        assertThat(response.contentType()).startsWith("application/json");
        JsonNode json = response.json();
        assertThat(json.propertyNames()).containsExactlyInAnyOrder(
                "id", "payerAccountId", "payeeAccountId", "amountCents", "status", "createdAt");
        assertThat(json.get("payerAccountId").asString()).isEqualTo(payer.toString());
        assertThat(json.get("payeeAccountId").asString()).isEqualTo(payee.toString());
        assertThat(json.get("amountCents").asLong()).isEqualTo(2_500);
        assertThat(json.get("createdAt").asString()).endsWith("Z");
        assertThat(Instant.parse(json.get("createdAt").asString()))
                .isBetween(before, Instant.now().plusMillis(1));
        assertThat(jdbc.queryForObject("select id from transfer where idempotency_key = ?", UUID.class, key))
                .isEqualTo(UUID.fromString(json.get("id").asString()));
        assertRecorded(key, payer, payee, 2_500, "COMPLETED", null);
    }

    @Test
    void completedTransferMovesMoneyAndShowsInBothStatements() {
        UUID payer = accountWith(10_000);
        UUID payee = accountWith(300);

        UUID id = completed(payer, payee, 2_500);

        assertAccount(payer, 7_500, 2);
        assertAccount(payee, 2_800, 2);
        assertNewestItem(payer, -2_500);
        assertNewestItem(payee, 2_500);
        List<Map<String, Object>> entries = jdbc.queryForList("""
                select e.account_id, e.amount_cents, e.type
                from ledger_entry e join transfer t on t.movement_id = e.movement_id
                where t.id = ? order by e.amount_cents""", id);
        assertThat(entries).containsExactly(
                Map.of("account_id", payer, "amount_cents", -2_500L, "type", "TRANSFER"),
                Map.of("account_id", payee, "amount_cents", 2_500L, "type", "TRANSFER"));
    }

    @Test
    void canSpendOneCentAndThenTheExactBalance() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);

        completed(payer, payee, 1);
        completed(payer, payee, 999);

        assertAccount(payer, 0, 3);
        assertAccount(payee, 1_000, 2);
    }

    @Test
    void insufficientBalanceIsRecordedAndMovesNothing() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(50);
        String key = newKey();

        assertProblem(transfer(key, payer, payee, 1_001), 422, "INSUFFICIENT_BALANCE");

        assertRecorded(key, payer, payee, 1_001, "REJECTED", "INSUFFICIENT_BALANCE");
        assertAccount(payer, 1_000, 1);
        assertAccount(payee, 50, 1);
    }

    @Test
    void rejectsMissingKey() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);

        assertProblem(postRaw("/transfers", body(payer, payee, 100)), 400, "INVALID_REQUEST");

        assertNothingHappened(payer, payee);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "com espaco", "com.ponto", "com/barra", "com:dois-pontos", "com+mais", "com,virgula",
        // 65 caracteres
        "a2345678901234567890123456789012345678901234567890123456789012345"
    })
    void rejectsInvalidKey(String key) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);

        assertProblem(transfer(key, payer, payee, 100), 400, "INVALID_REQUEST");

        assertNothingHappened(payer, payee);
    }

    @Test
    void acceptsKeysAtTheSizeLimitsWithEveryKindOfCharacter() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String longest = "Az09-_" + "x".repeat(22) + UUID.randomUUID();
        assertThat(longest).hasSize(64);

        assertCompleted(transfer(longest, payer, payee, 100));
        assertCompleted(transfer("Z", payer, payee, 100));

        assertAccount(payer, 800, 3);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "{",
        "[]",
        "{}",
        "{'payeeAccountId':'PAYEE','amountCents':100}",
        "{'payerAccountId':null,'payeeAccountId':'PAYEE','amountCents':100}",
        "{'payerAccountId':'','payeeAccountId':'PAYEE','amountCents':100}",
        "{'payerAccountId':'nao-e-uuid','payeeAccountId':'PAYEE','amountCents':100}",
        "{'payerAccountId':'PAYER','amountCents':100}",
        "{'payerAccountId':'PAYER','payeeAccountId':null,'amountCents':100}",
        "{'payerAccountId':'PAYER','payeeAccountId':'','amountCents':100}",
        "{'payerAccountId':'PAYER','payeeAccountId':'nao-e-uuid','amountCents':100}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE'}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':null}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':0}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':-1}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':100000000001}",
        // Não cabe em long
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':9223372036854775808}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':10.5}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':10.0}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':1e2}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':'100'}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':'cem'}",
        "{'payerAccountId':'PAYER','payeeAccountId':'PAYEE','amountCents':''}"
    })
    void rejectsInvalidBodyWithoutTakingTheKey(String template) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        String invalid = template.replace('\'', '"')
                .replace("PAYER", payer.toString()).replace("PAYEE", payee.toString());

        assertProblem(transferRaw(key, invalid), 400, "INVALID_REQUEST");

        assertThat(recordedWithKey(key)).isZero();
        assertNothingHappened(payer, payee);
        assertCompleted(transfer(key, payer, payee, 100));
    }

    /** O formato da resposta precisa ser recusado antes de mover o dinheiro, não na hora de escrever. */
    @Test
    void unacceptableResponseFormatMovesNothingAndDoesNotTakeTheKey() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        assertProblem(transferAccepting("application/xml", key, body(payer, payee, 100)), 406, "INVALID_REQUEST");

        assertThat(recordedWithKey(key)).isZero();
        assertNothingHappened(payer, payee);
        assertCompleted(transferAccepting("application/json", key, body(payer, payee, 100)));
        assertAccount(payer, 900, 2);
        assertAccount(payee, 100, 1);
    }

    @Test
    void businessErrorIsProblemJsonEvenWhenClientAcceptsOnlyJson() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);

        // O assertProblem exige application/problem+json
        assertProblem(transferAccepting("application/json", newKey(), body(payer, payee, 1_001)),
                422, "INSUFFICIENT_BALANCE");
    }

    private Response transferAccepting(String accept, String key, String body) {
        return postRaw("/transfers", body, Map.of("Idempotency-Key", key, "Accept", accept));
    }

    /** O JSON é válido, então só o tamanho pode causar a recusa. */
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void refusesBodyOverTheLimitAndAcceptsTheExactSize(boolean chunked, boolean spacesFirst) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        Map<String, String> headers = Map.of("Idempotency-Key", key);
        String json = body(payer, payee, 100);

        for (int size : new int[] {MAX_BODY_BYTES + 1, 10 * MAX_BODY_BYTES}) {
            String tooBig = padded(json, size, spacesFirst);
            assertProblem(chunked ? postChunked("/transfers", tooBig, headers) : transferRaw(key, tooBig),
                    413, "INVALID_REQUEST");
        }
        assertThat(recordedWithKey(key)).isZero();
        assertNothingHappened(payer, payee);

        String exact = padded(json, MAX_BODY_BYTES, spacesFirst);
        assertCompleted(chunked ? postChunked("/transfers", exact, headers) : transferRaw(key, exact));
        assertAccount(payer, 900, 2);
    }

    @Test
    void highestValidAmountIsRejectedByTheLimitAndNotByTheFormat() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        assertProblem(transfer(key, payer, payee, MAX_ACCEPTED_AMOUNT), 422, "TRANSFER_LIMIT_EXCEEDED");

        assertRecorded(key, payer, payee, MAX_ACCEPTED_AMOUNT, "REJECTED", "TRANSFER_LIMIT_EXCEEDED");
    }

    @Test
    void sameAccountIsNotRecordedAndDoesNotTakeTheKey() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        assertProblem(transfer(key, payer, payer, 100), 422, "SAME_ACCOUNT");

        assertThat(recordedWithKey(key)).isZero();
        assertNothingHappened(payer, payee);
        assertCompleted(transfer(key, payer, payee, 100));
    }

    @ParameterizedTest
    @CsvSource({"unknown,payer", "unknown,payee", "system,payer", "system,payee"})
    void unavailableAccountIsNotRecordedAndDoesNotTakeTheKey(String kind, String side) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        UUID unavailable = kind.equals("system") ? UUID.fromString(SYSTEM_ID) : UUID.randomUUID();
        String key = newKey();

        Response response = side.equals("payer")
                ? transfer(key, unavailable, payee, 100)
                : transfer(key, payer, unavailable, 100);

        assertProblem(response, 404, "ACCOUNT_NOT_FOUND");
        assertThat(recordedWithKey(key)).isZero();
        assertThat(recordedFor(unavailable)).isZero();
        assertNothingHappened(payer, payee);
        assertCompleted(transfer(key, payer, payee, 100));
    }

    /** Cada requisição tem dois problemas, e vale o que vem primeiro na ordem do contrato. */
    @Test
    void reportsTheFirstErrorInContractOrder() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        UUID unknown = UUID.randomUUID();

        assertProblem(transfer(payer, payer, 0), 400, "INVALID_REQUEST");
        assertProblem(transfer(unknown, unknown, 100), 422, "SAME_ACCOUNT");
        assertProblem(transfer(payer, unknown, MAX_AMOUNT + 1), 404, "ACCOUNT_NOT_FOUND");
        // Passa dos dois limites e do saldo
        assertProblem(transfer(payer, payee, DAILY_LIMIT + 1), 422, "TRANSFER_LIMIT_EXCEEDED");

        assertAccount(payer, 1_000, 1);
    }

    private void assertNewestItem(UUID account, long amountCents) {
        JsonNode item = statement(account).get("items").get(0);
        assertThat(item.get("type").asString()).isEqualTo("TRANSFER");
        assertThat(item.get("amountCents").asLong()).isEqualTo(amountCents);
    }

    /** Vale para contas criadas com 1.000 no pagador e zero no recebedor. */
    private void assertNothingHappened(UUID payer, UUID payee) {
        assertThat(recordedFor(payer)).isZero();
        assertThat(recordedFor(payee)).isZero();
        assertAccount(payer, 1_000, 1);
        assertAccount(payee, 0, 0);
    }
}
