package com.payflow.account;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.IntegrationTest;
import com.payflow.support.TestCpfs;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

@ExtendWith(OutputCaptureExtension.class)
class AccountApiIT extends IntegrationTest {

    @Autowired
    private AccountService accountService;

    @Autowired
    private TransactionTemplate transaction;

    @Test
    void createsAccountWithZeroBalanceAndMaskedDocument() {
        String cpf = TestCpfs.next();

        Response response = createAccount("Ana de Teste", cpf);

        assertThat(response.status()).isEqualTo(201);
        JsonNode json = response.json();
        assertThat(UUID.fromString(json.get("id").asString())).isNotNull();
        assertThat(json.get("holderName").asString()).isEqualTo("Ana de Teste");
        assertThat(json.get("balanceCents").asLong()).isZero();
        assertThat(json.get("maskedDocument").asString()).isEqualTo(TestCpfs.masked(cpf));
        assertThat(json.propertyNames())
                .containsExactlyInAnyOrder("id", "holderName", "maskedDocument", "balanceCents");
        assertDoesNotLeak(response.body(), cpf);
    }

    @Test
    void acceptsDocumentWithPunctuation() {
        String cpf = TestCpfs.next();

        Response response = createAccount("Bruno de Teste", TestCpfs.formatted(cpf));

        assertThat(response.status()).isEqualTo(201);
        assertThat(response.json().get("maskedDocument").asString()).isEqualTo(TestCpfs.masked(cpf));
        assertDoesNotLeak(response.body(), cpf);
    }

    @Test
    void returnsAccountById() {
        String cpf = TestCpfs.next();
        JsonNode created = createAccount("Carla de Teste", cpf).json();

        Response response = get("/accounts/" + created.get("id").asString());

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.json()).isEqualTo(created);
        assertDoesNotLeak(response.body(), cpf);
    }

    @Test
    void listsClientAccountsWithoutSystemAccount() {
        String cpf = TestCpfs.next();
        String id = createAccount("Davi de Teste", cpf).json().get("id").asString();

        List<JsonNode> accounts = allAccounts();

        assertThat(accounts).extracting(a -> a.get("id").asString())
                .contains(id).doesNotContain(SYSTEM_ID).doesNotHaveDuplicates();
        // totalItems é conferido em cada página pelo allAccounts
        assertThat(accounts).hasSize(customersInDatabase());
        assertThat(accounts.getLast()).isEqualTo(get("/accounts/" + id).json());
        assertDoesNotLeak(accounts.toString(), cpf);
    }

    @Test
    void listsAccountsFromOldestToNewestInPages() {
        List<String> created = List.of(
                newAccount().toString(), newAccount().toString(), newAccount().toString());

        List<String> all = allAccounts().stream().map(a -> a.get("id").asString()).toList();

        assertThat(all.subList(all.size() - 3, all.size())).isEqualTo(created);
        for (int page = 0; page < 3; page++) {
            JsonNode json = get("/accounts?page=" + page + "&size=2").json();
            assertThat(json.get("page").asInt()).isEqualTo(page);
            assertThat(json.get("size").asInt()).isEqualTo(2);
            assertThat(json.get("items").valueStream().map(a -> a.get("id").asString()))
                    .containsExactlyElementsOf(all.subList(page * 2, page * 2 + 2));
        }
    }

    @Test
    void accountListUsesDefaultPageAndEndsEmpty() {
        int total = customersInDatabase();

        JsonNode first = get("/accounts").json();
        assertThat(first.propertyNames()).containsExactlyInAnyOrder("items", "page", "size", "totalItems");
        assertThat(first.get("page").asInt()).isZero();
        assertThat(first.get("size").asInt()).isEqualTo(20);
        assertThat(first.get("items")).hasSize(Math.min(20, total));
        assertThat(first.get("totalItems").asInt()).isEqualTo(total);

        JsonNode afterLast = get("/accounts?size=100&page=" + (total / 100 + 1)).json();
        assertThat(afterLast.get("items").isArray()).isTrue();
        assertThat(afterLast.get("items")).isEmpty();
        assertThat(afterLast.get("totalItems").asInt()).isEqualTo(total);
    }

    private List<JsonNode> allAccounts() {
        int total = customersInDatabase();
        List<JsonNode> accounts = new ArrayList<>();
        for (int page = 0; page <= total / 100; page++) {
            Response response = get("/accounts?size=100&page=" + page);
            assertThat(response.status()).as(response.body()).isEqualTo(200);
            assertThat(response.json().get("totalItems").asInt()).isEqualTo(total);
            response.json().get("items").forEach(accounts::add);
        }
        return accounts;
    }

    private int customersInDatabase() {
        return jdbc.queryForObject("select count(*) from account where type = 'CUSTOMER'", Integer.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/statement"})
    void hidesSystemAccount(String suffix) {
        assertProblem(get("/accounts/" + SYSTEM_ID + suffix), 404, "ACCOUNT_NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/statement"})
    void returnsNotFoundForUnknownAccount(String suffix) {
        assertProblem(get("/accounts/" + UUID.randomUUID() + suffix), 404, "ACCOUNT_NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/statement"})
    void rejectsInvalidUuid(String suffix) {
        assertProblem(get("/accounts/nao-e-uuid" + suffix), 400, "INVALID_REQUEST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"size=0", "size=-1", "size=101", "page=-1", "page=abc", "size=abc"})
    void rejectsInvalidPagination(String query) {
        UUID id = newAccount();
        assertProblem(get("/accounts/" + id + "/statement?" + query), 400, "INVALID_REQUEST");
        assertProblem(get("/accounts?" + query), 400, "INVALID_REQUEST");
    }

    @ParameterizedTest
    @ValueSource(strings = {"size=1", "size=100"})
    void acceptsPaginationLimits(String query) {
        assertThat(get("/accounts/" + newAccount() + "/statement?" + query).status()).isEqualTo(200);
        assertThat(get("/accounts?" + query).status()).isEqualTo(200);
    }

    @Test
    void rejectsMalformedPercentEncoding() {
        UUID id = newAccount();
        assertProblem(getUnchecked("/accounts/" + id + "/statement?page=%zz"), 400, "INVALID_REQUEST");
        assertProblem(getUnchecked("/accounts?page=%zz"), 400, "INVALID_REQUEST");
    }

    /** O segundo caso não tem boundary, então nem daria para ler as partes. */
    @ParameterizedTest
    @ValueSource(strings = {"multipart/form-data; boundary=limite-de-teste", "multipart/form-data"})
    void rejectsMultipart(String contentType) {
        String body = "--limite-de-teste\r\nContent-Disposition: form-data; name=\"holderName\"\r\n\r\nAna\r\n"
                + "--limite-de-teste--\r\n";

        Response response = post("/accounts", contentType, HttpRequest.BodyPublishers.ofString(body), Map.of());

        assertProblem(response, 415, "INVALID_REQUEST");
    }

    /** O formato da resposta precisa ser recusado antes de criar a conta, não na hora de escrever. */
    @Test
    void unacceptableResponseFormatCreatesNothing() {
        String cpf = TestCpfs.next();
        String json = accountBody("Formato Recusado", cpf);
        int before = customersInDatabase();

        Response refused = postRaw("/accounts", json, Map.of("Accept", "application/xml"));

        assertProblem(refused, 406, "INVALID_REQUEST");
        assertDoesNotLeak(refused.body(), cpf);
        assertThat(customersInDatabase()).isEqualTo(before);

        Response created = postRaw("/accounts", json, Map.of("Accept", "application/json"));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        // O assertProblem exige application/problem+json, mesmo que o cliente só aceite application/json
        assertProblem(postRaw("/accounts", json, Map.of("Accept", "application/json")),
                409, "DOCUMENT_ALREADY_REGISTERED");
    }

    /** O JSON é válido, então só o tamanho pode causar a recusa. */
    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void refusesBodyOverTheLimitAndAcceptsTheExactSize(boolean chunked, boolean spacesFirst) {
        String cpf = TestCpfs.next();
        String json = accountBody("Corpo Grande", cpf);
        int before = customersInDatabase();

        for (int size : new int[] {MAX_BODY_BYTES + 1, 10 * MAX_BODY_BYTES}) {
            String tooBig = padded(json, size, spacesFirst);
            Response response = chunked
                    ? postChunked("/accounts", tooBig, Map.of()) : postRaw("/accounts", tooBig);
            assertProblem(response, 413, "INVALID_REQUEST");
            assertDoesNotLeak(response.body(), cpf);
        }
        assertThat(customersInDatabase()).isEqualTo(before);

        String exact = padded(json, MAX_BODY_BYTES, spacesFirst);
        Response response = chunked ? postChunked("/accounts", exact, Map.of()) : postRaw("/accounts", exact);
        assertThat(response.status()).as(response.body()).isEqualTo(201);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Ana\u202EMaria", "Ana\u200BMaria", "Ana\u0085Maria", "Ana\u0085"})
    void rejectsInvisibleCharactersInHolderName(String holderName) {
        int before = customersInDatabase();

        assertProblem(createAccount(holderName, TestCpfs.next()), 400, "INVALID_REQUEST");

        assertThat(customersInDatabase()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(strings = {"João D'Ávila-Souza", "Conceição Müller", "Ana M. Lima"})
    void acceptsAccentsAndPunctuationInHolderName(String holderName) {
        Response response = createAccount(holderName, TestCpfs.next());

        assertThat(response.status()).as(response.body()).isEqualTo(201);
        assertThat(response.json().get("holderName").asString()).isEqualTo(holderName);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "{",
        "[]",
        "{}",
        "{\"holderName\":\"Sem Documento\"}",
        "{\"holderName\":null,\"document\":\"%s\"}",
        "{\"holderName\":\"   \",\"document\":\"%s\"}",
        "{\"document\":\"%s\"}",
        "{\"holderName\":\"Cortado\",\"document\":\"%s\"",
        "{\"holderName\":\"Documento vazio\",\"document\":\"\"}",
        "{\"holderName\":\"Com letras\",\"document\":\"%sabc\"}",
        "{\"holderName\":\"Digito a mais\",\"document\":\"%s0\"}",
        "{\"holderName\":\"Repetido\",\"document\":\"11111111111\"}",
        "{\"holderName\":\"Tipo errado\",\"document\":{\"valor\":\"%s\"}}"
    })
    void rejectsInvalidBody(String template) {
        String cpf = TestCpfs.next();

        Response response = postRaw("/accounts", template.replace("%s", cpf));

        assertProblem(response, 400, "INVALID_REQUEST");
        assertDoesNotLeak(response.body(), cpf);
    }

    @Test
    void rejectsHolderNameLongerThanColumn() {
        assertProblem(createAccount("a".repeat(5000), TestCpfs.next()), 400, "INVALID_REQUEST");
    }

    @Test
    void rejectsWrongCheckDigitWithoutEchoingIt(CapturedOutput output) {
        String wrong = TestCpfs.withWrongDigit(TestCpfs.next());

        for (String document : List.of(wrong, TestCpfs.formatted(wrong))) {
            Response response = createAccount("Digito Errado", document);
            assertProblem(response, 400, "INVALID_REQUEST");
            assertDoesNotLeak(response.body(), wrong);
        }
        assertDoesNotLeak(output.getAll(), wrong);
    }

    @Test
    void rejectsRepeatedDocumentWithAndWithoutPunctuation(CapturedOutput output) {
        String cpf = TestCpfs.next();
        assertThat(createAccount("Primeira", cpf).status()).isEqualTo(201);

        for (String document : List.of(cpf, TestCpfs.formatted(cpf))) {
            Response response = createAccount("Segunda", document);
            assertProblem(response, 409, "DOCUMENT_ALREADY_REGISTERED");
            assertDoesNotLeak(response.body(), cpf);
        }
        assertDoesNotLeak(output.getAll(), cpf);
    }

    @Test
    void simultaneousRegistrationsCreateOnlyOneAccount(CapturedOutput output) throws Exception {
        int attempts = 10;
        String cpf = TestCpfs.next();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Response>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(attempts)) {
            for (int i = 0; i < attempts; i++) {
                String document = i % 2 == 0 ? cpf : TestCpfs.formatted(cpf);
                futures.add(pool.submit(() -> {
                    start.await();
                    return createAccount("Simultânea", document);
                }));
            }
            start.countDown();

            int created = 0;
            for (Future<Response> future : futures) {
                Response response = future.get(90, TimeUnit.SECONDS);
                assertDoesNotLeak(response.body(), cpf);
                if (response.status() == 201) {
                    created++;
                } else {
                    assertProblem(response, 409, "DOCUMENT_ALREADY_REGISTERED");
                }
            }
            assertThat(created).isEqualTo(1);
        }
        // O erro de chave duplicada do PostgreSQL costuma trazer os valores da linha
        assertDoesNotLeak(output.getAll(), cpf);
    }

    /** Força a corrida: a consulta prévia não vê o primeiro cadastro, e só o índice único barra o segundo. */
    @Test
    void uniqueIndexRejectsRegistrationThatPassedTheCheck(CapturedOutput output) throws Exception {
        String cpf = TestCpfs.next();
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {
            Future<Response> second = transaction.execute(status -> {
                accountService.create("Ainda sem commit", cpf);
                Future<Response> request = pool.submit(() -> createAccount("Concorrente", cpf));
                awaitBlockedInsert();
                return request;
            });

            Response response = second.get(60, TimeUnit.SECONDS);

            assertProblem(response, 409, "DOCUMENT_ALREADY_REGISTERED");
            assertDoesNotLeak(response.body(), cpf);
        }
        assertDoesNotLeak(output.getAll(), cpf);
    }

    private void awaitBlockedInsert() {
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForObject("""
                select count(*) from pg_stat_activity
                where wait_event_type = 'Lock' and query ilike 'insert into account%'""", Long.class) == 1);
    }

    @Test
    void storesDocumentEncrypted() {
        String cpf = TestCpfs.next();
        String id = createAccount("Cifrada", cpf).json().get("id").asString();

        String stored = jdbc.queryForObject(
                "select document_encrypted from account where id = ?::uuid", String.class, id);

        assertThat(stored).startsWith("v1:");
        assertDoesNotLeak(stored, cpf);
        assertThat(stored).doesNotContain(base64(cpf), base64(TestCpfs.formatted(cpf)));
        String decoded = new String(
                Base64.getDecoder().decode(stored.substring(3)), StandardCharsets.ISO_8859_1);
        assertDoesNotLeak(decoded, cpf);
        // nonce (12) + CPF (11) + autenticação do GCM (16)
        assertThat(decoded).hasSize(39);
    }

    @Test
    void storesHashWithoutExposingDocument() {
        String cpf = TestCpfs.next();
        String id = createAccount("Com Hash", cpf).json().get("id").asString();

        String row = jdbc.queryForObject(
                "select a::text from account a where id = ?::uuid", String.class, id);

        assertDoesNotLeak(row, cpf);
    }

    @Test
    void unexpectedErrorReturnsGenericMessage() {
        String cpf = TestCpfs.next();
        String id = createAccount("Corrompida", cpf).json().get("id").asString();
        String original = jdbc.queryForObject(
                "select document_encrypted from account where id = ?::uuid", String.class, id);
        // Uma versão desconhecida no banco simula uma falha interna de verdade
        jdbc.update("update account set document_encrypted = ? where id = ?::uuid",
                "v9:" + original.substring(3), id);
        try {
            Response response = get("/accounts/" + id);

            assertProblem(response, 500, "INTERNAL_ERROR");
            assertDoesNotLeak(response.body(), cpf);
            assertThat(response.body()).doesNotContain(original.substring(3), "v9", "AES");
        } finally {
            jdbc.update("update account set document_encrypted = ? where id = ?::uuid", original, id);
        }
    }

    private static void assertDoesNotLeak(String text, String cpf) {
        assertThat(text).doesNotContain(cpf, TestCpfs.formatted(cpf));
    }

    private static String base64(String text) {
        // Sem o preenchimento, que mudaria se o valor estivesse no meio de outro texto
        return Base64.getEncoder().withoutPadding()
                .encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }
}
