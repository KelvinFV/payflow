package com.payflow.shared;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.transfer.TransferTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * DNS rebinding: um site aponta o próprio domínio para 127.0.0.1 e chama a api com Host e Origin
 * iguais, o que o CORS trata como mesma origem. Só o Host denuncia o pedido.
 */
class AllowedHostIT extends TransferTestBase {

    private static final String EVIL = "site-malicioso.exemplo:8080";

    @ParameterizedTest
    @ValueSource(strings = {"/accounts", "/actuator/health", "/v3/api-docs", "/rota-inexistente"})
    void refusesAnotherHostOnEveryRoute(String path) {
        assertRefused(getWith(path, "Host: " + EVIL));
        assertRefused(getWith(path, "Host: " + EVIL, "Origin: http://" + EVIL));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "localhost.evil.com", "127.0.0.1.evil.com", "evil-localhost", "evil.com:80", "127.0.0.2", "[::2]"
    })
    void refusesHostsThatOnlyLookLikeTheAllowedOnes(String host) {
        assertRefused(getWith("/accounts", "Host: " + host));
    }

    @Test
    void forwardedHeadersDoNotReplaceTheHost() {
        for (String forwarded : List.of("X-Forwarded-Host: localhost", "Forwarded: host=localhost")) {
            assertRefused(getWith("/accounts", "Host: " + EVIL, forwarded));
        }
        assertThat(getWith("/accounts", "Host: localhost", "X-Forwarded-Host: " + EVIL).status()).isEqualTo(200);
    }

    /** O HTTP/1.0 permite omitir o Host. */
    @Test
    void refusesRequestWithoutHost() {
        assertRefused(getWith("/accounts"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "localhost", "localhost:8080", "LocalHost", "LOCALHOST:8080",
        "127.0.0.1", "127.0.0.1:8080", "[::1]", "[::1]:8080"
    })
    void acceptsTheAllowedHosts(String host) {
        Response response = getWith("/accounts", "Host: " + host);

        assertThat(response.status()).as(response.body()).isEqualTo(200);
        assertThat(response.json().has("items")).isTrue();
    }

    @ParameterizedTest
    // Vazio: sem Origin. A do web é aceita pelo CORS, mas não compensa o Host errado
    @ValueSource(strings = {"", "http://" + EVIL, WEB_ORIGIN})
    void anotherHostDoesNotTransfer(String origin) {
        UUID payer = accountWith(1_000);
        UUID payee = accountWith(0);
        String key = newKey();

        assertRefused(transferWith(EVIL, origin, key, body(payer, payee, 100)));

        assertThat(recordedWithKey(key)).isZero();
        assertThat(eventsFor(payer)).isEmpty();
        assertAccount(payer, 1_000, 1);
        assertAccount(payee, 0, 0);
        // O mesmo pedido com o Host certo passa, então a recusa foi só pelo Host, e a chave segue livre
        assertCompleted(transferWith("localhost", "", key, body(payer, payee, 100)));
        assertAccount(payer, 900, 2);
    }

    private Response getWith(String path, String... headers) {
        return sendUnchecked("GET " + path, List.of(headers), "");
    }

    private Response transferWith(String host, String origin, String key, String body) {
        List<String> headers = new ArrayList<>(
                List.of("Host: " + host, "Content-Type: application/json", "Idempotency-Key: " + key));
        if (!origin.isEmpty()) {
            headers.add("Origin: " + origin);
        }
        return sendUnchecked("POST /transfers", headers, body);
    }

    private static void assertRefused(Response response) {
        assertProblem(response, 403, "INVALID_REQUEST");
        assertThat(response.header("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.header("X-Frame-Options")).isEqualTo("DENY");
        assertThat(response.header("Cache-Control")).isEqualTo("no-store");
        assertThat(response.header("Access-Control-Allow-Origin")).isEmpty();
        // A resposta não repete o endereço recebido
        assertThat(response.body()).doesNotContain("malicioso", "evil");
    }
}
