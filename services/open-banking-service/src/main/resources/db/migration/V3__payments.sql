-- Single payments third parties initiate under a consent and customers authorise (ADR-0026). The payee is personal
-- data: encrypted with libs/crypto (ADR-0014) and erased once the payment is final, since the transfer keeps it; the
-- checks below make the database refuse a final payment that still holds it.
CREATE TABLE payment (
    id                     UUID          PRIMARY KEY,
    tpp_client_id          TEXT          NOT NULL CHECK (tpp_client_id ~ '^[a-z0-9][a-z0-9-]{0,62}$'),
    idempotency_key        TEXT          NOT NULL CHECK (idempotency_key ~ '^[A-Za-z0-9_-]{1,64}$'),
    consent_id             UUID          NOT NULL REFERENCES consent (id),
    customer_id            UUID          NOT NULL,
    debtor_account_id      UUID          NOT NULL,
    amount                 NUMERIC(19, 2) NOT NULL CHECK (amount > 0),
    currency               CHAR(3)       NOT NULL,
    creditor_iban          BYTEA,
    creditor_name          BYTEA,
    status                 TEXT          NOT NULL
        CHECK (status IN ('RECEIVED', 'AUTHORISING', 'AUTHORISED', 'REJECTED', 'EXPIRED', 'FAILED')),
    received_at            TIMESTAMPTZ   NOT NULL,
    authorisation_deadline TIMESTAMPTZ   NOT NULL,
    status_changed_at      TIMESTAMPTZ   NOT NULL,
    -- The login that authorised it, the transfer's maker in transfer-service.
    authorised_by          TEXT,
    transfer_id            UUID,
    failure_reason         TEXT          CHECK (failure_reason ~ '^[A-Z][A-Z0-9_]{0,63}$'),
    version                BIGINT        NOT NULL,
    -- A repeated request with the same key returns the payment the first one created.
    CONSTRAINT payment_idempotency_key_uk UNIQUE (tpp_client_id, idempotency_key),
    CHECK (authorisation_deadline > received_at),
    -- The payee is kept while the customer must see it or transfer-service may be asked again, and never after.
    CONSTRAINT payment_creditor_kept_while_open_ck CHECK (
        (status IN ('RECEIVED', 'AUTHORISING')) = (creditor_iban IS NOT NULL AND creditor_name IS NOT NULL)
        AND (creditor_iban IS NULL) = (creditor_name IS NULL)),
    CHECK ((status IN ('AUTHORISING', 'AUTHORISED', 'FAILED')) = (authorised_by IS NOT NULL)),
    CHECK ((status = 'AUTHORISED') = (transfer_id IS NOT NULL)),
    CHECK ((status = 'FAILED') = (failure_reason IS NOT NULL))
);

-- A customer's payments, newest first.
CREATE INDEX payment_customer_idx ON payment (customer_id, received_at DESC);
-- The job finds payments nobody answered in time, and payments whose transfer-service answer was lost.
CREATE INDEX payment_received_deadline_idx ON payment (authorisation_deadline) WHERE status = 'RECEIVED';
CREATE INDEX payment_authorising_idx ON payment (status_changed_at) WHERE status = 'AUTHORISING';
