package com.payflow.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.IntegrationTest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import tools.jackson.databind.JsonNode;

/** As contas de demonstração são criadas na subida do contexto; nenhum outro teste mexe nelas. */
class SeedIT extends IntegrationTest {

    private static final List<String> SEED_MASKS =
            List.of("***.456.789-**", "***.654.321-**", "***.444.777-**");

    @Autowired
    private SeedRunner seedRunner;

    @Test
    void startsWithThreeAccountsWhoseDepositIsPosted() {
        List<JsonNode> seeds = seeds();

        assertThat(seeds).extracting(a -> a.get("maskedDocument").asString())
                .containsExactlyInAnyOrderElementsOf(SEED_MASKS);
        for (JsonNode seed : seeds) {
            long balance = seed.get("balanceCents").asLong();
            JsonNode statement = get("/accounts/" + seed.get("id").asString() + "/statement").json();
            assertThat(balance).isPositive();
            assertThat(statement.get("totalItems").asLong()).isEqualTo(1);
            assertThat(statement.get("items").get(0).get("type").asString()).isEqualTo("DEPOSIT");
            assertThat(statement.get("items").get(0).get("amountCents").asLong()).isEqualTo(balance);
        }
    }

    @Test
    void runningAgainDoesNotDuplicate() {
        Map<String, Object> before = totals();

        seedRunner.run(new DefaultApplicationArguments());

        assertThat(totals()).isEqualTo(before);
        assertThat(seeds()).hasSize(3);
    }

    private List<JsonNode> seeds() {
        // As seeds são os clientes mais antigos: existem antes de qualquer teste rodar
        return get("/accounts?size=3").json().get("items").valueStream().toList();
    }

    private Map<String, Object> totals() {
        return jdbc.queryForMap("""
                select (select count(*) from account) as accounts,
                       (select count(*) from ledger_entry) as entries,
                       (select sum(balance_cents) from account where type = 'CUSTOMER') as balance""");
    }
}
