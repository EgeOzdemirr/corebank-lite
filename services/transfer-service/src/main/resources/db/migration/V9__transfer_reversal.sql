-- Reversals of posted transfers, always with maker-checker (ADR-0016). A reversal holds no personal data of its own:
-- accounts, IBANs and the beneficiary are those of the reversed transfer, read from its (encrypted) row.
CREATE TABLE transfer_reversal (
    id                UUID PRIMARY KEY,
    transfer_id       UUID        NOT NULL REFERENCES transfer (id),
    reason_code       VARCHAR(32) NOT NULL
        CHECK (reason_code IN ('DUPLICATE_TRANSFER', 'WRONG_AMOUNT', 'WRONG_BENEFICIARY', 'FRAUD_SUSPECTED',
                               'CUSTOMER_REQUEST')),
    requester_user_id VARCHAR(64) NOT NULL,
    checker_user_id   VARCHAR(64),
    status            VARCHAR(16) NOT NULL CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'POSTED', 'REJECTED')),
    rejection_code    VARCHAR(64),
    requested_at      TIMESTAMPTZ NOT NULL,
    approved_at       TIMESTAMPTZ,
    posted_at         TIMESTAMPTZ,
    rejected_at       TIMESTAMPTZ,
    -- Second line of defence behind the idempotency store, as for transfers (V2).
    idempotency_key   VARCHAR(64) NOT NULL,
    -- Of the request; recovery publishes the reversal's later events under it (ADR-0008).
    correlation_id    VARCHAR(64) NOT NULL,
    version           BIGINT      NOT NULL,
    -- Segregation of duties, also enforced by the domain.
    CONSTRAINT transfer_reversal_checker_is_not_requester_ck
        CHECK (checker_user_id IS NULL OR checker_user_id <> requester_user_id),
    CONSTRAINT transfer_reversal_rejection_code_iff_rejected_ck
        CHECK ((status = 'REJECTED') = (rejection_code IS NOT NULL))
);

-- One active reversal per transfer: the aggregate cannot see the others. A rejected or posted one does not count,
-- so a rejected request can be followed by a new one.
CREATE UNIQUE INDEX transfer_reversal_active_ux ON transfer_reversal (transfer_id)
    WHERE status IN ('PENDING_APPROVAL', 'APPROVED');

CREATE UNIQUE INDEX transfer_reversal_requester_idempotency_key_ux
    ON transfer_reversal (requester_user_id, idempotency_key);

-- The recovery job reads APPROVED reversals oldest first; few reversals are APPROVED at any time.
CREATE INDEX transfer_reversal_approved_ix ON transfer_reversal (approved_at, id) WHERE status = 'APPROVED';

-- Retries of reversal postings whose outcome was unknown, as transfer_posting_recovery does for transfers (V5).
CREATE TABLE reversal_posting_recovery (
    reversal_id     UUID        PRIMARY KEY REFERENCES transfer_reversal (id),
    attempts        INT         NOT NULL CHECK (attempts > 0),
    last_attempt_at TIMESTAMPTZ NOT NULL,
    next_attempt_at TIMESTAMPTZ NOT NULL
);

-- Reversals that need a human (ADR-0016); automatic recovery skips them.
CREATE TABLE reversal_review (
    reversal_id UUID        NOT NULL REFERENCES transfer_reversal (id),
    reason      VARCHAR(64) NOT NULL,
    detected_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (reversal_id, reason)
);
