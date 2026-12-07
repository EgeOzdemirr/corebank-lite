-- The message of every new audit record is stored encrypted (ADR-0014), and its hash covers the ciphertext: format
-- corebank-audit-chain/v2. Records written before this keep format v1 and their plaintext message: the trail is
-- append-only, and re-encrypting a record would break the chain at that record.
--
-- None of these statements touches a row (a constant default is stored in the catalogue, and dropping NOT NULL only
-- changes the column), so the append-only triggers are not involved. The new constraint reads every existing row once.

-- Which hash layout a record uses. The default fills the existing rows and is dropped at once, so every new record
-- names its format explicitly.
ALTER TABLE audit_record ADD COLUMN hash_format TEXT NOT NULL DEFAULT 'corebank-audit-chain/v1';
ALTER TABLE audit_record ALTER COLUMN hash_format DROP DEFAULT;

-- The encrypted message (Tink AES-256-GCM, key id prefix, bound to event_id). v2 records leave payload empty.
ALTER TABLE audit_record ADD COLUMN payload_ciphertext BYTEA;
ALTER TABLE audit_record ALTER COLUMN payload DROP NOT NULL;

-- Exactly one form of the message, the one the format hashes. A v2 record can never get a plaintext message, not even
-- with the triggers switched off: constraints still hold then.
ALTER TABLE audit_record ADD CONSTRAINT audit_record_payload_matches_format_ck CHECK (
    (hash_format = 'corebank-audit-chain/v1' AND payload IS NOT NULL AND payload_ciphertext IS NULL)
    OR (hash_format = 'corebank-audit-chain/v2' AND payload IS NULL AND payload_ciphertext IS NOT NULL));
