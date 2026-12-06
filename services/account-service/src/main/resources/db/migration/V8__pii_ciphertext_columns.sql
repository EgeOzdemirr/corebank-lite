-- Personal data is stored encrypted (ADR-0014). The ciphertext columns stay nullable until V9 has encrypted the
-- existing rows; V10 then drops the plaintext columns and makes the new ones mandatory.
ALTER TABLE account
    ADD COLUMN holder_name_ciphertext BYTEA,
    ADD COLUMN holder_tckn_ciphertext BYTEA,
    -- HMAC-SHA256 of the TCKN: finds a customer's accounts without decrypting a row.
    ADD COLUMN holder_tckn_index      BYTEA;

ALTER TABLE outbox_event ADD COLUMN payload_ciphertext BYTEA;
