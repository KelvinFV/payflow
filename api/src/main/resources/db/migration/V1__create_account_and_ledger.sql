CREATE TABLE account (
    id                 UUID         PRIMARY KEY,
    type               VARCHAR(10)  NOT NULL,
    holder_name        VARCHAR(120) NOT NULL,
    document_encrypted VARCHAR(100),
    document_hash      VARCHAR(64),
    balance_cents      BIGINT       NOT NULL,
    created_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT account_type_check CHECK (type IN ('CUSTOMER', 'SYSTEM')),
    CONSTRAINT account_balance_check CHECK (type = 'SYSTEM' OR balance_cents >= 0),
    CONSTRAINT account_document_check CHECK (
        type = 'SYSTEM' OR (document_encrypted IS NOT NULL AND document_hash IS NOT NULL)
    ),
    CONSTRAINT account_document_hash_key UNIQUE (document_hash)
);

-- Só pode existir uma conta interna
CREATE UNIQUE INDEX account_single_system_idx ON account (type) WHERE type = 'SYSTEM';

-- Contrapartida dos depósitos. O id é fixo porque o código precisa conhecê-lo.
INSERT INTO account (id, type, holder_name, balance_cents, created_at)
VALUES ('00000000-0000-0000-0000-000000000001', 'SYSTEM', 'SYSTEM', 0, now());

CREATE TABLE ledger_entry (
    id           UUID        PRIMARY KEY,
    movement_id  UUID        NOT NULL,
    account_id   UUID        NOT NULL REFERENCES account (id),
    type         VARCHAR(20) NOT NULL,
    amount_cents BIGINT      NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL,
    CONSTRAINT ledger_entry_type_check CHECK (type IN ('DEPOSIT')),
    CONSTRAINT ledger_entry_amount_check CHECK (amount_cents <> 0)
);

-- No máximo um débito (negativo) e um crédito (positivo) por movimento
CREATE UNIQUE INDEX ledger_entry_movement_side_idx ON ledger_entry (movement_id, (amount_cents > 0));

CREATE INDEX ledger_entry_statement_idx ON ledger_entry (account_id, created_at DESC, id DESC);

-- Erro em lançamento se corrige com um novo movimento, nunca alterando o antigo
CREATE FUNCTION reject_ledger_entry_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'ledger_entry is append-only';
END;
$$;

CREATE TRIGGER ledger_entry_append_only
    BEFORE UPDATE OR DELETE ON ledger_entry
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_entry_change();
