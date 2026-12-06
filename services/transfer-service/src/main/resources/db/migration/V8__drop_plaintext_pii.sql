-- V7 encrypted every row; the plaintext columns go and the ciphertext becomes mandatory (ADR-0014).
ALTER TABLE transfer
    DROP COLUMN source_iban,
    DROP COLUMN target_iban,
    DROP COLUMN beneficiary_name;
ALTER TABLE transfer
    ALTER COLUMN source_iban_ciphertext SET NOT NULL,
    ALTER COLUMN target_iban_ciphertext SET NOT NULL,
    ALTER COLUMN beneficiary_name_ciphertext SET NOT NULL;

ALTER TABLE outbox_event DROP COLUMN payload;
ALTER TABLE outbox_event ALTER COLUMN payload_ciphertext SET NOT NULL;

-- DROP COLUMN only hides a column, and V7's updates left the old row versions behind: both still hold the plaintext
-- in the table files. Rewriting the tables keeps only live rows and nulls dropped columns. It locks the tables for
-- the duration, which is short here; WAL and backups taken before keep the plaintext until they expire (ADR-0014).
CLUSTER transfer USING transfer_pkey;
ALTER TABLE transfer SET WITHOUT CLUSTER;
CLUSTER outbox_event USING outbox_event_pkey;
ALTER TABLE outbox_event SET WITHOUT CLUSTER;
