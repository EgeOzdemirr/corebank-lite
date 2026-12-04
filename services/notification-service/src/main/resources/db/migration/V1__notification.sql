-- notification-service (ADR-0010): which transfer outcome events were handled, and which notifications went out.

-- Event ids this consumer has handled, marked in the transaction that records the notifications, so a redelivered
-- event is recognised and skipped.
CREATE TABLE processed_events (
    event_id     UUID PRIMARY KEY,
    processed_at TIMESTAMPTZ NOT NULL
);

-- One row per notification sent. Deliberately no address and no text: they are personal data and are only handed to
-- the sender. The recipient is identified by account.
CREATE TABLE notification (
    id                   UUID PRIMARY KEY,
    event_id             UUID        NOT NULL,
    transfer_id          UUID        NOT NULL,
    template             TEXT        NOT NULL CHECK (template IN ('TRANSFER_SENT', 'TRANSFER_RECEIVED', 'TRANSFER_FAILED')),
    channel              TEXT        NOT NULL CHECK (channel IN ('EMAIL', 'SMS')),
    recipient_role       TEXT        NOT NULL CHECK (recipient_role IN ('SENDER', 'BENEFICIARY')),
    recipient_account_id UUID        NOT NULL,
    sent_at              TIMESTAMPTZ NOT NULL,
    CONSTRAINT notification_once_uk UNIQUE (event_id, template, channel)
);

CREATE INDEX notification_transfer_ix ON notification (transfer_id);
