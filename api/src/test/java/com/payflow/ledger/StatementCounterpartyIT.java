package com.payflow.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.TestCpfs;
import com.payflow.transfer.TransferTestBase;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/** counterpartyName: para quem foi ou de quem veio cada transferência do extrato. */
class StatementCounterpartyIT extends TransferTestBase {

    private record Holder(UUID id, String name, String cpf) {}

    /** O que interessa de um item, para comparar o extrato inteiro de uma vez. */
    private record Line(String type, long amountCents, String counterpartyName) {}

    @Test
    void eachSideSeesTheNameOfTheOther() {
        Holder payer = holder("Ângela D'Ávila");
        Holder payee = holder("João & Filhos");
        deposit(payer.id(), 1_000);

        completed(payer.id(), payee.id(), 300);

        assertThat(lines(page(payer, 0, 20))).containsExactly(
                new Line("TRANSFER", -300, "João & Filhos"), new Line("DEPOSIT", 1_000, null));
        assertThat(lines(page(payee, 0, 20))).containsExactly(new Line("TRANSFER", 300, "Ângela D'Ávila"));
    }

    @Test
    void depositHasTheFieldAsNullAndHidesTheSystemAccount() {
        Holder holder = holder("Titular do Depósito");
        deposit(holder.id(), 500);

        Response response = page(holder, 0, 20);

        JsonNode item = response.json().get("items").get(0);
        assertThat(item.has("counterpartyName")).isTrue();
        assertThat(item.get("counterpartyName").isNull()).isTrue();
        assertThat(response.body()).doesNotContainIgnoringCase("system").doesNotContain(SYSTEM_ID);
    }

    @Test
    void itemsHaveOnlyTheContractFieldsAndNothingElseAboutTheOther() {
        Holder payer = holder("Pagadora Um");
        Holder payee = holder("Recebedor Dois");
        deposit(payer.id(), 1_000);
        completed(payer.id(), payee.id(), 100);

        for (Holder owner : List.of(payer, payee)) {
            Response response = page(owner, 0, 20);

            assertThat(response.json().get("items").valueStream()).isNotEmpty().allSatisfy(item ->
                    assertThat(item.propertyNames()).containsExactlyInAnyOrder(
                            "id", "type", "amountCents", "counterpartyName", "createdAt"));
            for (Holder holder : List.of(payer, payee)) {
                assertThat(response.body()).doesNotContain(holder.id().toString(), holder.cpf(),
                        TestCpfs.formatted(holder.cpf()), TestCpfs.masked(holder.cpf()));
            }
        }
    }

    /** Buscar o nome junta outras tabelas, e uma junção errada repete ou perde itens entre as páginas. */
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 100})
    void pagesKeepTheOrderTheTotalAndTheRightNames(int size) {
        Holder owner = holder("Dona do Extrato");
        Holder ana = holder("Ana Souza");
        Holder bruno = holder("Bruno Lima");
        // Duas contas com o mesmo nome continuam sendo duas contas
        Holder otherAna = holder("Ana Souza");
        deposit(bruno.id(), 1_000);
        deposit(otherAna.id(), 1_000);

        // Do mais antigo para o mais novo; cada valor aparece uma vez só
        deposit(owner.id(), 1_000);
        completed(owner.id(), ana.id(), 11);
        completed(bruno.id(), owner.id(), 12);
        completed(owner.id(), otherAna.id(), 13);
        deposit(owner.id(), 14);
        completed(otherAna.id(), owner.id(), 15);
        completed(owner.id(), bruno.id(), 16);
        // Estas não entram no extrato: uma foi rejeitada e a outra é entre outras contas
        assertProblem(transfer(owner.id(), ana.id(), 5_000), 422, "INSUFFICIENT_BALANCE");
        completed(bruno.id(), ana.id(), 17);

        List<Line> expected = List.of(
                new Line("TRANSFER", -16, "Bruno Lima"),
                new Line("TRANSFER", 15, "Ana Souza"),
                new Line("DEPOSIT", 14, null),
                new Line("TRANSFER", -13, "Ana Souza"),
                new Line("TRANSFER", 12, "Bruno Lima"),
                new Line("TRANSFER", -11, "Ana Souza"),
                new Line("DEPOSIT", 1_000, null));
        List<Line> seen = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        int pages = (expected.size() + size - 1) / size;
        for (int number = 0; number < pages; number++) {
            Response response = page(owner, number, size);
            JsonNode page = response.json();
            assertThat(page.get("totalItems").asLong()).isEqualTo(expected.size());
            assertThat(page.get("items").size()).isEqualTo(Math.min(size, expected.size() - number * size));
            page.get("items").forEach(item -> ids.add(item.get("id").asString()));
            seen.addAll(lines(response));
        }

        assertThat(seen).isEqualTo(expected);
        assertThat(ids).hasSize(expected.size());
        assertThat(page(owner, pages, size).json().get("items")).isEmpty();
    }

    private Holder holder(String name) {
        String cpf = TestCpfs.next();
        Response response = createAccount(name, cpf);
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return new Holder(UUID.fromString(response.json().get("id").asString()), name, cpf);
    }

    private Response page(Holder holder, int number, int size) {
        Response response = get("/accounts/" + holder.id() + "/statement?page=" + number + "&size=" + size);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response;
    }

    private static List<Line> lines(Response response) {
        return response.json().get("items").valueStream().map(item -> {
            JsonNode name = item.get("counterpartyName");
            assertThat(name).as("counterpartyName presente, mesmo que nulo").isNotNull();
            return new Line(item.get("type").asString(), item.get("amountCents").asLong(),
                    name.isNull() ? null : name.asString());
        }).toList();
    }
}
