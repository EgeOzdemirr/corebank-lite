-- Second line of defence behind the idempotency store (ADR-0006): a maker cannot create two transfers with the same
-- Idempotency-Key, even if the store was bypassed (expired lease, store outage, a bug). Rows from before this
-- migration have no key; NULLs never collide in a unique index.
ALTER TABLE transfer ADD COLUMN idempotency_key VARCHAR(64);

CREATE UNIQUE INDEX transfer_maker_idempotency_key_ux ON transfer (maker_user_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
