-- Personal data is stored encrypted (ADR-0014). The ciphertext columns stay nullable until V7 has encrypted the
-- existing rows; V8 then drops the plaintext columns and makes the new ones mandatory.
ALTER TABLE transfer
    ADD COLUMN source_iban_ciphertext      BYTEA,
    ADD COLUMN target_iban_ciphertext      BYTEA,
    ADD COLUMN beneficiary_name_ciphertext BYTEA;

ALTER TABLE outbox_event ADD COLUMN payload_ciphertext BYTEA;
