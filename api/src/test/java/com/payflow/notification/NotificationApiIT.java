package com.payflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.IntegrationTest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** GET /accounts/{id}/notifications. Grava pelo serviço, sem Kafka, para escolher as datas. */
class NotificationApiIT extends IntegrationTest {

    private static final Instant BASE = Instant.parse("2026-12-31T23:59:58.123456Z");

    @Autowired
    private NotificationService notificationService;

    @Test
    void goesFromNewestToOldestInPages() {
        UUID account = newAccount();
        UUID other = newAccount();
        // Fora de ordem: vale a data do evento, não a de chegada
        for (int second : new int[] {3, 1, 5, 2, 4}) {
            record(account, other, second, BASE.plusSeconds(second));
        }

        assertThat(amounts(page(account, "?page=0&size=2"))).containsExactly(5L, 4L);
        assertThat(amounts(page(account, "?page=1&size=2"))).containsExactly(3L, 2L);
        assertThat(amounts(page(account, "?page=2&size=2"))).containsExactly(1L);
        assertThat(amounts(page(account, "?page=3&size=2"))).isEmpty();
        assertThat(amounts(page(account, "?size=100"))).containsExactly(5L, 4L, 3L, 2L, 1L);

        JsonNode page = page(account, "?page=1&size=2");
        assertThat(page.propertyNames()).containsExactlyInAnyOrder("items", "page", "size", "totalItems");
        assertThat(page.get("page").asInt()).isEqualTo(1);
        assertThat(page.get("size").asInt()).isEqualTo(2);
        assertThat(page.get("totalItems").asLong()).isEqualTo(5);
        JsonNode item = page.get("items").get(0);
        assertThat(item.propertyNames()).containsExactlyInAnyOrder(
                "id", "type", "transferId", "amountCents", "rejectionReason", "createdAt");
        assertThat(item.get("type").asString()).isEqualTo("TRANSFER_SENT");
        assertThat(item.get("rejectionReason").isNull()).isTrue();
        assertThat(item.get("createdAt").asString()).endsWith("Z");
        assertThat(Instant.parse(item.get("createdAt").asString())).isEqualTo(BASE.plusSeconds(3));
        // O valor é positivo também para quem pagou, e cada conta vê só as próprias
        assertThat(page(other, "").get("items").valueStream().map(i -> i.get("type").asString()))
                .hasSize(5).containsOnly("TRANSFER_RECEIVED");
    }

    @Test
    void sameInstantNeitherRepeatsNorSkipsBetweenPages() {
        UUID account = newAccount();
        UUID other = newAccount();
        for (int amount = 1; amount <= 6; amount++) {
            record(account, other, amount, BASE);
        }

        List<Long> seen = new ArrayList<>();
        for (int page = 0; page < 6; page++) {
            seen.addAll(amounts(page(account, "?size=1&page=" + page)));
        }

        assertThat(seen).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L);
    }

    @Test
    void accountWithoutNotificationsHasAnEmptyPage() {
        JsonNode page = page(newAccount(), "");

        assertThat(page.get("items").isArray()).isTrue();
        assertThat(page.get("items")).isEmpty();
        assertThat(page.get("page").asInt()).isZero();
        assertThat(page.get("size").asInt()).isEqualTo(20);
        assertThat(page.get("totalItems").asLong()).isZero();
    }

    @Test
    void unknownAndSystemAccountsAreNotFound() {
        assertProblem(get(path(UUID.randomUUID())), 404, "ACCOUNT_NOT_FOUND");
        assertProblem(get(path(SYSTEM_ID)), 404, "ACCOUNT_NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "size=0", "size=-1", "size=101", "page=abc", "size=1.5", "page=99999999999"})
    void refusesInvalidPaging(String query) {
        assertProblem(get(path(newAccount()) + "?" + query), 400, "INVALID_REQUEST");
    }

    @Test
    void refusesInvalidIdAndFormat() {
        assertProblem(get(path("nao-e-uuid")), 400, "INVALID_REQUEST");
        assertProblem(get(path(newAccount()), Map.of("Accept", "application/xml")), 406, "INVALID_REQUEST");
    }

    private void record(UUID payer, UUID payee, long amountCents, Instant occurredAt) {
        notificationService.record(new TransferNotice(
                UUID.randomUUID(), occurredAt, UUID.randomUUID(), payer, payee, amountCents, null));
    }

    private static String path(Object account) {
        return "/accounts/" + account + "/notifications";
    }

    private JsonNode page(UUID account, String query) {
        Response response = get(path(account) + query);
        assertThat(response.status()).as(response.body()).isEqualTo(200);
        return response.json();
    }

    private static List<Long> amounts(JsonNode page) {
        return page.get("items").valueStream().map(item -> item.get("amountCents").asLong()).toList();
    }
}
