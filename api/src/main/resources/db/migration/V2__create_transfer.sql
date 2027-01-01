CREATE TABLE transfer (
    id               UUID        PRIMARY KEY,
    idempotency_key  VARCHAR(64) NOT NULL,
    payer_account_id UUID        NOT NULL REFERENCES account (id),
    payee_account_id UUID        NOT NULL REFERENCES account (id),
    amount_cents     BIGINT      NOT NULL,
    status           VARCHAR(10) NOT NULL,
    rejection_reason VARCHAR(40),
    movement_id      UUID,
    created_at       TIMESTAMPTZ NOT NULL,
    CONSTRAINT transfer_idempotency_key_key UNIQUE (idempotency_key),
    CONSTRAINT transfer_movement_id_key UNIQUE (movement_id),
    CONSTRAINT transfer_accounts_check CHECK (payer_account_id <> payee_account_id),
    CONSTRAINT transfer_amount_check CHECK (amount_cents > 0),
    CONSTRAINT transfer_status_check CHECK (status IN ('COMPLETED', 'REJECTED')),
    CONSTRAINT transfer_rejection_reason_check CHECK (
        rejection_reason IN ('TRANSFER_LIMIT_EXCEEDED', 'DAILY_LIMIT_EXCEEDED', 'INSUFFICIENT_BALANCE')
    ),
    -- Concluída tem movimento e não tem motivo; rejeitada é o contrário
    CONSTRAINT transfer_outcome_check CHECK (
        (status = 'COMPLETED') = (movement_id IS NOT NULL)
        AND (status = 'REJECTED') = (rejection_reason IS NOT NULL)
    )
);

-- Soma do limite diário: só as concluídas contam
CREATE INDEX transfer_daily_total_idx ON transfer (payer_account_id, created_at) WHERE status = 'COMPLETED';

ALTER TABLE ledger_entry DROP CONSTRAINT ledger_entry_type_check;
ALTER TABLE ledger_entry ADD CONSTRAINT ledger_entry_type_check CHECK (type IN ('DEPOSIT', 'TRANSFER'));
