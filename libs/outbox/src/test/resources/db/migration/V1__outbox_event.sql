-- The outbox table as the services have it (account-service V1, V6, V8, V10, V11): the library's tests run against it.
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
