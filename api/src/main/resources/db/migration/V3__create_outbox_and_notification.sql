CREATE TABLE outbox_event (
    -- Ordem de envio. Transações podem confirmar fora desta ordem, então ela não serve para
    -- marcar "até onde já foi enviado": quem diz isso é sent_at, linha por linha.
    sequence   BIGINT      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id         UUID        NOT NULL,
    type       VARCHAR(40) NOT NULL,
    event_key  VARCHAR(64) NOT NULL,
    payload    TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    sent_at    TIMESTAMPTZ,
    CONSTRAINT outbox_event_id_key UNIQUE (id)
);

CREATE INDEX outbox_event_pending_idx ON outbox_event (sequence) WHERE sent_at IS NULL;

CREATE TABLE notification (
    id               UUID        PRIMARY KEY,
    event_id         UUID        NOT NULL,
    account_id       UUID        NOT NULL REFERENCES account (id),
    type             VARCHAR(20) NOT NULL,
    -- Sem FK: o consumidor só conhece o evento, não as tabelas de transferência
    transfer_id      UUID        NOT NULL,
    amount_cents     BIGINT      NOT NULL,
    rejection_reason VARCHAR(40),
    created_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT notification_event_account_key UNIQUE (event_id, account_id),
    CONSTRAINT notification_type_check CHECK (
        type IN ('TRANSFER_SENT', 'TRANSFER_RECEIVED', 'TRANSFER_REJECTED')
    ),
    CONSTRAINT notification_amount_check CHECK (amount_cents > 0),
    CONSTRAINT notification_rejection_reason_check CHECK (
        rejection_reason IN ('TRANSFER_LIMIT_EXCEEDED', 'DAILY_LIMIT_EXCEEDED', 'INSUFFICIENT_BALANCE')
    ),
    CONSTRAINT notification_outcome_check CHECK (
        (type = 'TRANSFER_REJECTED') = (rejection_reason IS NOT NULL)
    )
);

CREATE INDEX notification_list_idx ON notification (account_id, created_at DESC, id DESC);
