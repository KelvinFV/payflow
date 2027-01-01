package com.payflow.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base dos testes com banco. Todas as classes herdam a mesma configuração, então a suíte inteira
 * usa um contêiner e um contexto Spring. O Ryuk remove o contêiner no fim da execução.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTest {

    protected static final String SYSTEM_ID = "00000000-0000-0000-0000-000000000001";

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:18-alpine").withStartupTimeout(Duration.ofMinutes(4));

    private static final HttpClient HTTP =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static {
        POSTGRES.start();
    }

    @Autowired
    protected JdbcTemplate jdbc;

    @Value("${local.server.port}")
    private int port;

    // Tem prioridade sobre o .env e as variáveis de ambiente: o banco de desenvolvimento fica fora
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("payflow.crypto.data-key", () -> TestKeys.TEST_ONLY_DATA_KEY);
        registry.add("payflow.crypto.hash-key", () -> TestKeys.TEST_ONLY_HASH_KEY);
        registry.add("payflow.seed.enabled", () -> "true");
    }

    protected record Response(int status, String contentType, String body) {
        public JsonNode json() {
            return JSON.readTree(body);
        }
    }

    protected Response get(String path) {
        return send(HttpRequest.newBuilder().GET(), path);
    }

    protected Response postRaw(String path, String body) {
        return send(HttpRequest.newBuilder()
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)), path);
    }

    protected Response createAccount(String holderName, String document) {
        return postRaw("/accounts", JSON.writeValueAsString(
                Map.of("holderName", holderName, "document", document)));
    }

    /** Cria uma conta com CPF novo e devolve o id. */
    protected UUID newAccount() {
        Response response = createAccount("Titular de Teste", TestCpfs.next());
        assertThat(response.status()).as(response.body()).isEqualTo(201);
        return UUID.fromString(response.json().get("id").asString());
    }

    protected static void assertProblem(Response response, int status, String code) {
        assertThat(response.status()).as(response.body()).isEqualTo(status);
        assertThat(response.contentType()).startsWith("application/problem+json");
        JsonNode json = response.json();
        assertThat(json.path("status").asInt()).isEqualTo(status);
        assertThat(json.path("code").asString()).isEqualTo(code);
        assertThat(json.path("type").asString()).isNotBlank();
        assertThat(json.path("title").asString()).isNotBlank();
        assertThat(json.path("detail").asString()).isNotBlank();
        assertThat(json.has("trace")).isFalse();
        assertThat(json.has("exception")).isFalse();
        assertThat(response.body())
                .doesNotContain("Exception", "com.payflow", "org.springframework", "java.", "\\tat ")
                .doesNotContainIgnoringCase("select ", "insert into", "constraint", "ledger_entry", "hibernate");
    }

    private Response send(HttpRequest.Builder request, String path) {
        try {
            HttpResponse<String> response = HTTP.send(
                    request.uri(URI.create("http://localhost:" + port + path))
                            .timeout(Duration.ofSeconds(60)).build(),
                    HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(),
                    response.headers().firstValue("Content-Type").orElse(""), response.body());
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao chamar " + path, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
