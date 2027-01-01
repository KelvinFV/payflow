package com.payflow.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.EventTestBase;
import com.payflow.support.TestCpfs;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** O que a transferência deixa na fila de eventos, antes de qualquer envio. */
class OutboxEventIT extends EventTestBase {

    @Test
    void completedTransferSavesOneEventWithTheContractFieldsOnly() {
        String payerCpf = TestCpfs.next();
        String payeeCpf = TestCpfs.next();
        UUID payer = accountOf("Pagadora Sigilosa", payerCpf);
        UUID payee = accountOf("Recebedor Sigiloso", payeeCpf);
        deposit(payer, 1_000);

        Response response = transfer(payer, payee, 250);

        assertCompleted(response);
        assertThat(eventsFor(payer)).hasSize(1).isEqualTo(eventsFor(payee));
        Map<String, Object> row = eventsFor(payer).getFirst();
        assertThat(row).containsEntry("type", "transfer.completed")
                .containsEntry("event_key", payer.toString())
                .containsEntry("sent_at", null);
        String payload = (String) row.get("payload");
        JsonNode event = MAPPER.readTree(payload);
        assertContractFields(event);
        assertThat(event.get("eventId").asString()).isEqualTo(row.get("id").toString());
        assertThat(event.get("type").asString()).isEqualTo("transfer.completed");
        assertThat(event.get("occurredAt").asString()).endsWith("Z")
                .isEqualTo(response.json().get("createdAt").asString());
        assertThat(event.get("transferId").asString()).isEqualTo(response.json().get("id").asString());
        assertThat(event.get("payerAccountId").asString()).isEqualTo(payer.toString());
        assertThat(event.get("payeeAccountId").asString()).isEqualTo(payee.toString());
        assertThat(event.get("amountCents").isIntegralNumber()).isTrue();
        assertThat(event.get("amountCents").asLong()).isEqualTo(250);
        assertThat(event.get("rejectionReason").isNull()).isTrue();
        assertThat(payload).doesNotContainIgnoringCase("sigilos").doesNotContain("***");
        for (String cpf : List.of(payerCpf, payeeCpf)) {
            assertThat(payload).doesNotContain(cpf, TestCpfs.formatted(cpf));
        }
    }

    @ParameterizedTest
    @CsvSource({"1001, INSUFFICIENT_BALANCE", "500001, TRANSFER_LIMIT_EXCEEDED"})
    void rejectedTransferSavesOneEventWithTheReason(long amount, String reason) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);

        assertProblem(transfer(payer, payee, amount), 422, reason);

        assertThat(eventsFor(payer)).hasSize(1);
        JsonNode event = MAPPER.readTree((String) eventsFor(payer).getFirst().get("payload"));
        assertContractFields(event);
        assertThat(event.get("type").asString()).isEqualTo("transfer.rejected");
        assertThat(event.get("rejectionReason").asString()).isEqualTo(reason);
        assertThat(event.get("amountCents").asLong()).isEqualTo(amount);
    }

    @Test
    void requestsThatSaveNoTransferSaveNoEvent() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        long before = allEvents();

        assertProblem(transfer(payer, payee, 0), 400, "INVALID_REQUEST");
        assertProblem(transfer("chave invalida", payer, payee, 100), 400, "INVALID_REQUEST");
        assertProblem(transferRaw(newKey(), "{"), 400, "INVALID_REQUEST");
        assertProblem(transfer(payer, UUID.randomUUID(), 100), 404, "ACCOUNT_NOT_FOUND");
        assertProblem(transfer(UUID.randomUUID(), payee, 100), 404, "ACCOUNT_NOT_FOUND");
        assertProblem(transfer(payer, SYSTEM_ID, 100), 404, "ACCOUNT_NOT_FOUND");
        assertProblem(transfer(payer, payer, 100), 422, "SAME_ACCOUNT");

        assertThat(allEvents()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(longs = {100, 5_000})
    void repeatedKeySavesNoOtherEvent(long amount) throws Exception {
        // 100 é concluída e 5.000 é rejeitada
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();
        List<Callable<Response>> requests = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            requests.add(() -> transfer(key, payer, payee, amount));
        }

        sendTogether(requests);
        assertThat(eventsFor(payer)).hasSize(1);

        transfer(key, payer, payee, amount);
        assertProblem(transfer(key, payer, payee, amount + 1), 422, "IDEMPOTENCY_KEY_REUSED");
        assertThat(eventsFor(payer)).hasSize(1);

        // Também depois de o evento já ter saído
        publishAll();
        transfer(key, payer, payee, amount);
        assertThat(eventsFor(payer)).hasSize(1);
    }

    private static void assertContractFields(JsonNode event) {
        assertThat(event.propertyNames()).containsExactlyInAnyOrder("eventId", "type", "occurredAt",
                "transferId", "payerAccountId", "payeeAccountId", "amountCents", "rejectionReason");
    }

    private UUID accountOf(String holderName, String cpf) {
        Response response = createAccount(holderName, cpf);
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.json().get("id").asString());
    }

    private long allEvents() {
        return jdbc.queryForObject("select count(*) from outbox_event", Long.class);
    }
}
