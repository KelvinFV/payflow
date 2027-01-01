package com.payflow.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Base dos testes com banco. Todas as classes herdam a mesma configuração, então a suíte inteira
 * usa um PostgreSQL, um Kafka e um contexto Spring. O Ryuk remove os contêineres no fim da execução.
 *
 * <p>O agendamento do publicador fica desligado: os eventos só saem quando um teste chama
 * {@code publishPending}, e nenhum teste disputa a fila com ele.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class IntegrationTest {

    protected static final String SYSTEM_ID = "00000000-0000-0000-0000-000000000001";

    /** Limites fixos, para os testes não dependerem do padrão da aplicação. */
    protected static final long MAX_AMOUNT = 500_000;
    protected static final long DAILY_LIMIT = 1_000_000;

    protected static final int MAX_BODY_BYTES = 16_384;

    /** Diferente do padrão da aplicação, para os testes mostrarem que a configuração é usada. */
    protected static final String WEB_ORIGIN = "http://web-de-teste.localhost:3999";

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:18-alpine").withStartupTimeout(Duration.ofMinutes(4));

    /** Listener do Kafka que anuncia o endereço do proxy; os dados do contêiner são descartáveis. */
    private static final int PROXIED_PORT = 19092;

    private static final KafkaProxy KAFKA_PROXY = new KafkaProxy();

    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.4.0")
            .withListener("0.0.0.0:" + PROXIED_PORT, KAFKA_PROXY::address)
            .withEnv("KAFKA_HEAP_OPTS", "-Xms128m -Xmx256m")
            // O padrão, 128 MB, não caberia com folga neste heap
            .withEnv("KAFKA_LOG_CLEANER_DEDUPE_BUFFER_SIZE", "16777216")
            .withStartupTimeout(Duration.ofMinutes(4));

    private static final HttpClient HTTP =
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static {
        KAFKA.addExposedPort(PROXIED_PORT);
        Startables.deepStart(POSTGRES, KAFKA).join();
        KAFKA_PROXY.forwardTo(KAFKA.getHost(), KAFKA.getMappedPort(PROXIED_PORT));
    }

    @Autowired
    protected JdbcTemplate jdbc;

    @Value("${local.server.port}")
    private int port;

    // Tem prioridade sobre o .env e as variáveis de ambiente: o banco e o Kafka de desenvolvimento
    // ficam fora
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.kafka.bootstrap-servers", KAFKA_PROXY::address);
        // Estas duas venceriam a geral se alguém as definisse no .env
        registry.add("spring.kafka.producer.bootstrap-servers", KAFKA_PROXY::address);
        registry.add("spring.kafka.consumer.bootstrap-servers", KAFKA_PROXY::address);
        registry.add("payflow.outbox.scheduler-enabled", () -> "false");
        registry.add("payflow.crypto.data-key", () -> TestKeys.TEST_ONLY_DATA_KEY);
        registry.add("payflow.crypto.hash-key", () -> TestKeys.TEST_ONLY_HASH_KEY);
        registry.add("payflow.web.origin", () -> WEB_ORIGIN);
        registry.add("payflow.web.allowed-hosts", () -> "localhost,127.0.0.1,[::1]");
        registry.add("payflow.seed.enabled", () -> "true");
        registry.add("payflow.transfer.max-amount-cents", () -> MAX_AMOUNT);
        registry.add("payflow.transfer.daily-limit-cents", () -> DAILY_LIMIT);
    }

    protected record Response(int status, HttpHeaders headers, String body) {
        public JsonNode json() {
            return JSON.readTree(body);
        }

        public String contentType() {
            return header("Content-Type");
        }

        /** Vazio quando o cabeçalho não veio; repetido, junta os valores, e a comparação exata falha. */
        public String header(String name) {
            return String.join(", ", headers.allValues(name));
        }
    }

    /** Endereço do Kafka de teste sem passar pelo proxy: funciona mesmo com a api sem acesso a ele. */
    protected static String directKafkaServers() {
        return KAFKA.getBootstrapServers();
    }

    /** Endereço que a api usa. */
    protected static String proxiedKafkaServers() {
        return KAFKA_PROXY.address();
    }

    /** Para a api, o Kafka sai do ar: as conexões caem e as novas são recusadas. */
    protected static void cutKafka() {
        KAFKA_PROXY.cut();
    }

    protected static void restoreKafka() {
        KAFKA_PROXY.restore();
    }

    protected Response get(String path) {
        return get(path, Map.of());
    }

    protected Response get(String path, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder().GET();
        headers.forEach(request::header);
        return send(request, path);
    }

    protected Response postRaw(String path, String body) {
        return postRaw(path, body, Map.of());
    }

    protected Response postRaw(String path, String body, Map<String, String> headers) {
        return post(path, "application/json", HttpRequest.BodyPublishers.ofString(body), headers);
    }

    /** Sem Content-Length: o servidor só descobre o tamanho enquanto lê. */
    protected Response postChunked(String path, String body, Map<String, String> headers) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return post(path, "application/json",
                HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(bytes)), headers);
    }

    protected Response post(
            String path, String contentType, HttpRequest.BodyPublisher body, Map<String, String> headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder().header("Content-Type", contentType).POST(body);
        headers.forEach(request::header);
        return send(request, path);
    }

    /** Preflight, a pergunta que o navegador faz antes de um pedido entre origens. */
    protected Response options(String path, Map<String, String> headers) {
        HttpRequest.Builder request =
                HttpRequest.newBuilder().method("OPTIONS", HttpRequest.BodyPublishers.noBody());
        headers.forEach(request::header);
        return send(request, path);
    }

    /** Completa o JSON com espaços, que não mudam o conteúdo, até o tamanho pedido em bytes. */
    protected static String padded(String json, int bytes, boolean spacesFirst) {
        String spaces = " ".repeat(bytes - json.getBytes(StandardCharsets.UTF_8).length);
        return spacesFirst ? spaces + json : json + spaces;
    }

    /** GET por soquete, para caminhos que o URI.create recusa. */
    protected Response getUnchecked(String target) {
        return sendUnchecked("GET " + target, List.of("Host: localhost"), "");
    }

    /**
     * Pedido por soquete, com a linha inicial e os cabeçalhos exatamente como escritos. O HttpClient
     * não deixa escolher o Host sem mudar uma propriedade global da JVM.
     */
    protected Response sendUnchecked(String methodAndTarget, List<String> headers, String body) {
        byte[] content = body.getBytes(StandardCharsets.UTF_8);
        List<String> lines = new ArrayList<>();
        // Em HTTP/1.0 a resposta vem sem chunked e termina quando a conexão fecha
        lines.add(methodAndTarget + " HTTP/1.0");
        lines.addAll(headers);
        lines.add("Content-Length: " + content.length);
        try (Socket socket = new Socket("localhost", port)) {
            socket.setSoTimeout(30_000);
            socket.getOutputStream().write(
                    (String.join("\r\n", lines) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(content);
            String[] parts = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                    .split("\r\n\r\n", 2);
            Map<String, List<String>> received = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            parts[0].lines().skip(1).map(line -> line.split(":", 2)).forEach(header ->
                    received.computeIfAbsent(header[0], _ -> new ArrayList<>()).add(header[1].strip()));
            return new Response(Integer.parseInt(parts[0].split(" ")[1]),
                    HttpHeaders.of(received, (name, value) -> true), parts[1]);
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao chamar " + methodAndTarget, e);
        }
    }

    protected Response createAccount(String holderName, String document) {
        return postRaw("/accounts", accountBody(holderName, document));
    }

    protected static String accountBody(String holderName, String document) {
        return JSON.writeValueAsString(Map.of("holderName", holderName, "document", document));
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
            return new Response(response.statusCode(), response.headers(), response.body());
        } catch (IOException e) {
            throw new IllegalStateException("Falha ao chamar " + path, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
