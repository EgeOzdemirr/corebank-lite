-- Consents of customers for third party providers (ADR-0026). Identifiers only: no name, IBAN or TCKN.
CREATE TABLE consent (
    id                     UUID        PRIMARY KEY,
    customer_id            UUID        NOT NULL,
    tpp_client_id          TEXT        NOT NULL CHECK (tpp_client_id ~ '^[a-z0-9][a-z0-9-]{0,62}$'),
    status                 TEXT        NOT NULL
        CHECK (status IN ('RECEIVED', 'AUTHORISED', 'REJECTED', 'REVOKED', 'EXPIRED')),
    valid_until            TIMESTAMPTZ NOT NULL,
    received_at            TIMESTAMPTZ NOT NULL,
    authorisation_deadline TIMESTAMPTZ NOT NULL,
    status_changed_at      TIMESTAMPTZ NOT NULL,
    version                BIGINT      NOT NULL,
    CHECK (authorisation_deadline > received_at),
    CHECK (valid_until > authorisation_deadline)
);

-- A customer's consents, newest first (the consent list of the next step).
CREATE INDEX consent_customer_idx ON consent (customer_id, received_at DESC);
-- The expiry job finds open consents whose time is up.
CREATE INDEX consent_open_deadline_idx ON consent (authorisation_deadline) WHERE status = 'RECEIVED';
CREATE INDEX consent_open_validity_idx ON consent (valid_until) WHERE status = 'AUTHORISED';

CREATE TABLE consent_scope (
    consent_id UUID NOT NULL REFERENCES consent (id),
    scope      TEXT NOT NULL CHECK (scope IN ('ACCOUNT_INFORMATION', 'PAYMENT_INITIATION')),
    PRIMARY KEY (consent_id, scope)
);

-- The accounts a consent covers, in the order the third party asked for them.
CREATE TABLE consent_account (
    consent_id UUID     NOT NULL REFERENCES consent (id),
    position   SMALLINT NOT NULL CHECK (position >= 0),
    account_id UUID     NOT NULL,
    PRIMARY KEY (consent_id, position),
    UNIQUE (consent_id, account_id)
);

-- The transactional outbox (ADR-0007), as the outbox library expects it. The column is named for the other services,
-- which encrypt the message; this service's messages hold identifiers only and are stored as plain UTF-8 (ADR-0026).
CREATE TABLE outbox_event (
    id                 UUID PRIMARY KEY,
    sequence_number    BIGINT GENERATED ALWAYS AS IDENTITY,
    aggregate_type     VARCHAR(64)  NOT NULL,
    aggregate_id       UUID         NOT NULL,
    event_type         VARCHAR(64)  NOT NULL,
    schema_version     INTEGER      NOT NULL,
    topic              VARCHAR(128) NOT NULL,
    partition_key      VARCHAR(64)  NOT NULL,
    payload_ciphertext BYTEA        NOT NULL,
    occurred_at        TIMESTAMPTZ  NOT NULL,
    published_at       TIMESTAMPTZ,
    trace_parent       VARCHAR(55),
    CONSTRAINT outbox_event_sequence_number_uk UNIQUE (sequence_number)
);

CREATE INDEX outbox_event_unpublished_ix ON outbox_event (sequence_number) WHERE published_at IS NULL;
CREATE INDEX outbox_event_unpublished_key_ix ON outbox_event (partition_key, sequence_number)
    WHERE published_at IS NULL;
CREATE INDEX outbox_event_published_ix ON outbox_event (published_at) WHERE published_at IS NOT NULL;
