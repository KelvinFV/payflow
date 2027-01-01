package com.payflow.notification;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/**
 * Lê a mensagem do tópico sem confiar nela. Byte que não é UTF-8 chega aqui já trocado por U+FFFD,
 * que nenhum campo aceita.
 */
final class TransferEventParser {

    private static final int MAX_BYTES = 16 * 1024;

    /** Ano de quatro dígitos e Z no fim: Instant.parse aceita outros fusos e anos que o banco não guarda. */
    private static final Pattern UTC_INSTANT = Pattern.compile("[0-9]{4}-[0-9T:.-]{1,30}Z");

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .withCoercionConfig(LogicalType.Textual, config -> config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
            .build();

    /** Ids e data como texto porque o Jackson também aceitaria UUID em Base64 e data como número. */
    record Message(
            String eventId,
            String type,
            String occurredAt,
            String transferId,
            String payerAccountId,
            String payeeAccountId,
            long amountCents,
            String rejectionReason) {}

    private TransferEventParser() {}

    static TransferNotice parse(String value) {
        if (value == null) {
            throw new InvalidEventException("mensagem sem conteúdo");
        }
        if (value.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new InvalidEventException("mensagem acima de 16 KB");
        }
        Message message = read(value);
        if (message.amountCents() <= 0) {
            throw new InvalidEventException("valor que não é positivo");
        }
        TransferNotice notice = new TransferNotice(
                uuid(message.eventId()),
                instant(message.occurredAt()),
                uuid(message.transferId()),
                uuid(message.payerAccountId()),
                uuid(message.payeeAccountId()),
                message.amountCents(),
                rejectionReason(message));
        if (notice.payerAccountId().equals(notice.payeeAccountId())) {
            throw new InvalidEventException("pagador igual ao recebedor");
        }
        return notice;
    }

    private static Message read(String value) {
        Message message;
        try {
            message = JSON.readValue(value, Message.class);
        } catch (JacksonException _) {
            // A causa fica de fora porque a mensagem dela cita o conteúdo
            throw new InvalidEventException("JSON fora do formato esperado");
        }
        // O literal null é um JSON válido
        if (message == null) {
            throw new InvalidEventException("JSON fora do formato esperado");
        }
        return message;
    }

    private static RejectionReason rejectionReason(Message message) {
        return switch (message.type()) {
            case "transfer.completed" -> {
                if (message.rejectionReason() != null) {
                    throw new InvalidEventException("motivo de rejeição incoerente com o tipo");
                }
                yield null;
            }
            case "transfer.rejected" -> {
                for (RejectionReason reason : RejectionReason.values()) {
                    if (reason.name().equals(message.rejectionReason())) {
                        yield reason;
                    }
                }
                throw new InvalidEventException("motivo de rejeição incoerente com o tipo");
            }
            case null, default -> throw new InvalidEventException("tipo de evento desconhecido");
        };
    }

    private static UUID uuid(String text) {
        try {
            // UUID.fromString aceita formas abreviadas, como 1-1-1-1-1
            UUID uuid = UUID.fromString(text == null ? "" : text);
            if (uuid.toString().equalsIgnoreCase(text)) {
                return uuid;
            }
        } catch (IllegalArgumentException _) {
            // cai no erro abaixo
        }
        throw new InvalidEventException("id que não é UUID");
    }

    private static Instant instant(String text) {
        try {
            if (text != null && UTC_INSTANT.matcher(text).matches()) {
                return Instant.parse(text);
            }
        } catch (DateTimeException _) {
            // cai no erro abaixo
        }
        throw new InvalidEventException("data inválida");
    }
}
