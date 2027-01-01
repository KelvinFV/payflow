package com.payflow.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.payflow.support.EventTestBase;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Mensagens que o consumidor não pode aceitar. Cada uma muda um ponto só de um evento válido. */
@ExtendWith(OutputCaptureExtension.class)
class InvalidMessageIT extends EventTestBase {

    private static final int MAX_MESSAGE_BYTES = 16 * 1024;
    private static final String SECRET = "conteudo-sigiloso";

    private UUID payer;
    private UUID payee;
    private Map<String, Object> event;

    @BeforeEach
    void createAccounts() {
        payer = newAccount();
        payee = newAccount();
        event = completedEvent(payer, payee, 777);
    }

    static Stream<Named<Function<Map<String, Object>, byte[]>>> invalidMessages() {
        List<Named<Function<Map<String, Object>, byte[]>>> cases = new ArrayList<>();
        // A mensagem inteira
        raw(cases, "nula", _ -> null);
        raw(cases, "vazia", _ -> new byte[0]);
        raw(cases, "não JSON", _ -> bytes(SECRET + " que não é JSON"));
        raw(cases, "literal null", _ -> bytes("null"));
        raw(cases, "lista", e -> bytes(List.of(e)));
        raw(cases, "JSON cortado", e -> bytes(json(e).substring(0, json(e).length() - 1)));
        raw(cases, "texto depois do JSON", e -> bytes(json(e) + SECRET));
        raw(cases, "campo repetido", e -> bytes(json(e).replace("{", "{\"amountCents\":1,")));
        raw(cases, "byte que não é UTF-8", e -> {
            byte[] value = bytes(json(e).replace("transfer.completed", "transfer.completed#"));
            value[new String(value, StandardCharsets.UTF_8).indexOf('#')] = (byte) 0xFF;
            return value;
        });
        raw(cases, "UTF-16", e -> json(e).getBytes(StandardCharsets.UTF_16));
        // Espaços não mudam o JSON: só o tamanho pode causar o descarte
        raw(cases, "um byte acima de 16 KB", e -> bytes(padded(json(e), MAX_MESSAGE_BYTES + 1, false)));
        raw(cases, "maior que o limite de leitura", e -> bytes(padded(json(e), 300_000, true)));

        // Campo a mais e campo faltando
        changed(cases, "campo a mais", e -> e.put("holderName", SECRET));
        for (String field : completedEvent(UUID.randomUUID(), UUID.randomUUID(), 1).keySet()) {
            changed(cases, "sem " + field, e -> e.remove(field));
            if (!field.equals("rejectionReason")) {
                changed(cases, field + " nulo", e -> e.put(field, null));
            }
            changed(cases, field + " do tipo errado", e -> e.put(field, List.of(SECRET)));
        }

        // Valor de cada campo
        changed(cases, "valor em texto", e -> e.put("amountCents", "777"));
        changed(cases, "valor com decimais", e -> e.put("amountCents", 7.5));
        changed(cases, "valor zero", e -> e.put("amountCents", 0));
        changed(cases, "valor negativo", e -> e.put("amountCents", -1));
        raw(cases, "valor que não cabe em long",
                e -> bytes(json(e).replace(":777", ":9223372036854775808")));
        changed(cases, "type desconhecido", e -> e.put("type", "transfer." + SECRET));
        changed(cases, "type em maiúsculas", e -> e.put("type", "TRANSFER.COMPLETED"));
        changed(cases, "type numérico", e -> e.put("type", 1));
        for (String field : List.of("eventId", "transferId", "payerAccountId", "payeeAccountId")) {
            changed(cases, field + " que não é UUID", e -> e.put(field, SECRET));
            changed(cases, field + " abreviado", e -> e.put(field, "1-1-1-1-1"));
        }
        changed(cases, "data inválida", e -> e.put("occurredAt", "2027-02-30T10:00:00Z"));
        changed(cases, "data fora de UTC", e -> e.put("occurredAt", "2027-01-01T10:00:00-03:00"));
        changed(cases, "data numérica", e -> e.put("occurredAt", 1_800_000_000));

        // Campos válidos que não combinam
        changed(cases, "concluída com motivo", e -> e.put("rejectionReason", "INSUFFICIENT_BALANCE"));
        changed(cases, "rejeitada sem motivo", e -> e.put("type", "transfer.rejected"));
        changed(cases, "motivo desconhecido", e -> {
            e.put("type", "transfer.rejected");
            e.put("rejectionReason", SECRET);
        });
        changed(cases, "motivo que não rejeita transferência", e -> {
            e.put("type", "transfer.rejected");
            e.put("rejectionReason", "SAME_ACCOUNT");
        });
        changed(cases, "pagador igual ao recebedor", e -> e.put("payeeAccountId", e.get("payerAccountId")));
        changed(cases, "pagador inexistente", e -> e.put("payerAccountId", UUID.randomUUID().toString()));
        // O pagador existe: a notificação dele também não pode ficar
        changed(cases, "recebedor inexistente", e -> e.put("payeeAccountId", UUID.randomUUID().toString()));
        return cases.stream();
    }

    @ParameterizedTest
    @MethodSource("invalidMessages")
    void isDiscardedAndTheNextOneIsProcessed(Function<Map<String, Object>, byte[]> spoil, CapturedOutput log) {
        // A cópia deixa o original inteiro para as conferências
        byte[] invalid = spoil.apply(new LinkedHashMap<>(event));

        assertOnlyTheNextIsProcessed(invalid, Map.of(), log);
    }

    /** Alguns desserializadores criam a classe que este cabeçalho indica; o nosso não pode olhar para ele. */
    @Test
    void typeHeaderDoesNotChooseAClass(CapturedOutput log) {
        Map<String, String> headers = Map.of(
                "__TypeId__", "org.springframework.context.support.FileSystemXmlApplicationContext",
                "__Key_TypeId__", "java.lang.ProcessBuilder");

        assertOnlyTheNextIsProcessed(bytes("\"http://127.0.0.1:1/" + SECRET + ".xml\""), headers, log);

        // O cabeçalho é ignorado, portanto também não atrapalha um evento válido
        send(List.of(bytes(event)), headers);
        awaitNotifications(payer, 2);
        awaitNotifications(payee, 2);
        assertThat(log.getAll()).doesNotContain("FileSystemXmlApplicationContext", "ProcessBuilder");
    }

    @Test
    void messageWithExactlyTheMaximumSizeIsAccepted() {
        send(padded(json(event), MAX_MESSAGE_BYTES, false));

        awaitNotifications(payer, 1);
        awaitNotifications(payee, 1);
    }

    private void assertOnlyTheNextIsProcessed(byte[] invalid, Map<String, String> headers, CapturedOutput log) {
        Map<String, Object> next = completedEvent(payer, payee, 42);

        // Arrays.asList porque uma das mensagens é nula
        send(Arrays.asList(invalid, bytes(next)), headers);

        for (UUID account : List.of(payer, payee)) {
            assertThat(awaitNotifications(account, 1).getFirst().get("transferId").asString())
                    .isEqualTo(next.get("transferId"));
        }
        assertThat(jdbc.queryForObject("select count(*) from notification where event_id::text = ?",
                Long.class, event.get("eventId"))).isZero();
        assertThat(log.getAll().lines().filter(line -> line.contains("Evento descartado"))).hasSize(1);
        assertThat(log.getAll()).doesNotContain(SECRET, payer.toString(), payee.toString(),
                        (String) event.get("eventId"), (String) event.get("transferId"))
                .doesNotContainIgnoringCase("insert into");
    }

    private static String json(Map<String, Object> event) {
        return MAPPER.writeValueAsString(event);
    }

    private static void raw(
            List<Named<Function<Map<String, Object>, byte[]>>> cases, String name,
            Function<Map<String, Object>, byte[]> message) {
        cases.add(Named.of(name, message));
    }

    private static void changed(
            List<Named<Function<Map<String, Object>, byte[]>>> cases, String name,
            Consumer<Map<String, Object>> change) {
        raw(cases, name, event -> {
            change.accept(event);
            return bytes(event);
        });
    }
}
