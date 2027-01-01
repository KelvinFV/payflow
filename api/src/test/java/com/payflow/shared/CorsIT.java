package com.payflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.transfer.TransferTestBase;
import java.net.http.HttpRequest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Chamadas do navegador (CORS) e cabeçalhos que toda resposta leva. */
class CorsIT extends TransferTestBase {

    private static final String OTHER_ORIGIN = "http://outro-site.exemplo";

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "/transfers|POST|idempotency-key,content-type",
        "/accounts|POST|content-type",
        "/accounts/" + SYSTEM_ID + "/notifications|GET|accept"
    })
    void acceptsThePreflightOfTheWeb(String path, String method, String headers) {
        Response response = preflight(path, WEB_ORIGIN, method, headers);

        assertThat(response.status()).as(response.body()).isEqualTo(200);
        assertAllowsOnlyTheWeb(response);
        assertSafeHeaders(response);
        assertThat(response.header("Access-Control-Allow-Methods").split(", ?")).contains(method)
                .doesNotContain("*", "DELETE", "PUT", "PATCH");
        assertThat(response.header("Access-Control-Allow-Headers").toLowerCase().split(", ?"))
                .contains(headers.split(",")).doesNotContain("*");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        OTHER_ORIGIN + "|POST|content-type",
        "null|POST|content-type",
        WEB_ORIGIN + "|DELETE|content-type",
        WEB_ORIGIN + "|POST|x-outro"
    })
    void refusesOtherPreflights(String origin, String method, String headers) {
        Response response = preflight("/transfers", origin, method, headers);

        assertRefused(response);
    }

    /** Com um cabeçalho permitido junto, a resposta é 200 e o navegador bloqueia o que não está na lista. */
    @Test
    void headerOutsideTheListIsNotAllowedAlongWithAnother() {
        Response response = preflight("/transfers", WEB_ORIGIN, "POST", "content-type,x-outro");

        assertAllowsOnlyTheWeb(response);
        assertThat(response.header("Access-Control-Allow-Headers")).isEqualToIgnoringCase("content-type");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        OTHER_ORIGIN, "null",
        // Parecidas com a do web: outro esquema, outra porta e a do web como começo de outro nome
        "https://web-de-teste.localhost:3999", "http://web-de-teste.localhost:3998",
        "http://web-de-teste.localhost", WEB_ORIGIN + ".exemplo"
    })
    void otherOriginsDoNotTransfer(String origin) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        assertRefused(transferFrom(origin, key, body(payer, payee, 100)));

        assertNothingSaved(key, payer, payee);
        // A chave continua livre
        Response accepted = transferFrom(WEB_ORIGIN, key, body(payer, payee, 100));
        assertCompleted(accepted);
        assertAllowsOnlyTheWeb(accepted);
        assertAccount(payer, 900, 2);
    }

    /** Formulário de outro site: o navegador envia sem preflight, então a recusa tem de ser no próprio pedido. */
    @Test
    void otherOriginsCannotSkipThePreflightNorReadAccounts() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        assertRefused(post("/transfers", "text/plain", HttpRequest.BodyPublishers.ofString(body(payer, payee, 100)),
                Map.of("Idempotency-Key", key, "Origin", OTHER_ORIGIN)));
        assertRefused(get("/accounts/" + payer, Map.of("Origin", OTHER_ORIGIN)));

        assertNothingSaved(key, payer, payee);
    }

    /** Outra forma de escrever o caminho não pode escapar do filtro e ainda chegar ao controller. */
    @ParameterizedTest
    @ValueSource(strings = {"/transfers/", "/transfers;a=b", "/%74ransfers", "//transfers", "/./transfers"})
    void otherSpellingsOfThePathDoNotTransferEither(String path) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        Response response = postRaw(path, body(payer, payee, 100),
                Map.of("Idempotency-Key", key, "Origin", OTHER_ORIGIN));

        assertThat(response.status()).isGreaterThanOrEqualTo(400);
        assertThat(response.header("Access-Control-Allow-Origin")).isEmpty();
        assertNothingSaved(key, payer, payee);
    }

    /** Sem a origem na resposta de erro, o navegador esconderia o code do web. */
    @Test
    void errorsAreReadableByTheWeb() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String valid = body(payer, payee, 100);

        assertReadableProblem(transferFrom(WEB_ORIGIN, newKey(), "{"), 400, "INVALID_REQUEST");
        assertReadableProblem(transferFrom(WEB_ORIGIN, newKey(), body(payer, UUID.randomUUID(), 100)),
                404, "ACCOUNT_NOT_FOUND");
        assertReadableProblem(get("/accounts", Map.of("Origin", WEB_ORIGIN, "Accept", "application/xml")),
                406, "INVALID_REQUEST");
        assertReadableProblem(transferFrom(WEB_ORIGIN, newKey(), padded(valid, MAX_BODY_BYTES + 1, false)),
                413, "INVALID_REQUEST");
        assertReadableProblem(transferFrom(WEB_ORIGIN, newKey(), body(payer, payee, 1_001)),
                422, "INSUFFICIENT_BALANCE");
    }

    @Test
    void requestsWithoutOriginWorkAndEveryResponseHasTheSafeHeaders() {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        Response ok = get("/accounts/" + payer);
        Response created = transfer(payer, payee, 100);

        assertThat(ok.status()).isEqualTo(200);
        assertCompleted(created);
        for (Response response : new Response[] {
            ok, created, get("/accounts"), get("/actuator/health"),
            expect(get("/swagger-ui/index.html"), 200),
            expect(transferRaw(newKey(), "{"), 400),
            expect(get("/accounts/" + UUID.randomUUID()), 404),
            expect(get("/rota-inexistente"), 404),
            expect(get("/transfers"), 405),
            expect(get("/accounts", Map.of("Accept", "application/xml")), 406),
            expect(transferRaw(newKey(), padded("{}", MAX_BODY_BYTES + 1, false)), 413),
            expect(post("/transfers", "text/plain", HttpRequest.BodyPublishers.ofString("{}"),
                    Map.of("Idempotency-Key", newKey())), 415),
            expect(transfer(payer, payer, 1), 422)
        }) {
            assertSafeHeaders(response);
            assertThat(response.headers().map().keySet())
                    .noneMatch(name -> name.toLowerCase().startsWith("access-control-"));
        }
    }

    private Response preflight(String path, String origin, String method, String headers) {
        return options(path, Map.of("Origin", origin,
                "Access-Control-Request-Method", method, "Access-Control-Request-Headers", headers));
    }

    private Response transferFrom(String origin, String key, String body) {
        return postRaw("/transfers", body, Map.of("Idempotency-Key", key, "Origin", origin));
    }

    private static Response expect(Response response, int status) {
        assertThat(response.status()).as(response.body()).isEqualTo(status);
        return response;
    }

    private static void assertAllowsOnlyTheWeb(Response response) {
        // A comparação é com o valor inteiro: "*", lista ou cabeçalho repetido falham
        assertThat(response.header("Access-Control-Allow-Origin")).isEqualTo(WEB_ORIGIN);
        assertThat(response.header("Access-Control-Allow-Credentials")).isEmpty();
        assertThat(response.header("Vary")).contains("Origin");
    }

    private static void assertReadableProblem(Response response, int status, String code) {
        assertProblem(response, status, code);
        assertAllowsOnlyTheWeb(response);
        assertSafeHeaders(response);
    }

    private static void assertRefused(Response response) {
        assertProblem(response, 403, "INVALID_REQUEST");
        assertThat(response.header("Access-Control-Allow-Origin")).isEmpty();
        assertThat(response.header("Access-Control-Allow-Credentials")).isEmpty();
        assertSafeHeaders(response);
    }

    private static void assertSafeHeaders(Response response) {
        assertThat(response.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.header("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.header("Cache-Control")).isEqualTo("no-store");
    }

    private void assertNothingSaved(String key, UUID payer, UUID payee) {
        assertThat(recordedWithKey(key)).isZero();
        assertThat(eventsFor(payer)).isEmpty();
        assertAccount(payer, 1_000, 1);
        assertAccount(payee, 0, 0);
    }
}
