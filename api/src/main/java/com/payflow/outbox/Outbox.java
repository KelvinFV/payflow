package com.payflow.outbox;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Fila de eventos no próprio banco: o evento existe se, e somente se, a mudança que ele conta existe. */
@Component
public class Outbox {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public Outbox(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Grava o evento na transação de quem chama; sem transação aberta, falha.
     *
     * @param key eventos com a mesma chave são entregues na ordem em que foram gravados
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(UUID eventId, String type, String key, Object payload) {
        jdbc.sql("""
                INSERT INTO outbox_event (id, type, event_key, payload, created_at)
                VALUES (:id, :type, :key, :payload, :createdAt)
                """)
                .param("id", eventId)
                .param("type", type)
                .param("key", key)
                .param("payload", json.writeValueAsString(payload))
                .param("createdAt", OffsetDateTime.now(ZoneOffset.UTC))
                .update();
    }
}
