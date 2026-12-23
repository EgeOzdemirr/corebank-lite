-- The holder of every account aml-monitor saw open, so that a new sanctions list version can be compared with the names
-- again (ADR-0031, decision K7). The name is personal data: stored only encrypted with AML_PII_KEYS, bound to table,
-- column and account id (ADR-0030). It is needed for as long as the account is open; no event says yet that one closed.
CREATE TABLE screened_party (
    account_id       UUID        PRIMARY KEY,
    -- The AccountOpened event that gave the name: what an alert from a re-screening names as its trigger.
    opening_event_id UUID        NOT NULL,
    currency         TEXT        NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    holder_name      BYTEA       NOT NULL,
    recorded_at      TIMESTAMPTZ NOT NULL,
    -- The rule version and list versions the name was last compared with, as one id; null until the first time.
    screened_with    UUID,
    screened_at      TIMESTAMPTZ,
    CONSTRAINT screened_party_screened_ck CHECK ((screened_with IS NULL) = (screened_at IS NULL))
);

CREATE INDEX screened_party_recorded_ix ON screened_party (recorded_at, account_id);
