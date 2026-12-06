-- V9 encrypted every row; the plaintext columns go and the ciphertext becomes mandatory (ADR-0014).
ALTER TABLE account DROP CONSTRAINT account_owner_matches_type_ck;
ALTER TABLE account
    DROP COLUMN holder_name,
    DROP COLUMN holder_tckn;
ALTER TABLE account ALTER COLUMN holder_name_ciphertext SET NOT NULL;
ALTER TABLE account ADD CONSTRAINT account_owner_matches_type_ck CHECK (
    (account_type = 'CUSTOMER' AND customer_id IS NOT NULL AND holder_tckn_ciphertext IS NOT NULL
        AND holder_tckn_index IS NOT NULL AND balance IS NOT NULL AND balance >= 0)
    OR (account_type = 'FUNDING' AND customer_id IS NULL AND holder_tckn_ciphertext IS NULL
        AND holder_tckn_index IS NULL AND balance IS NULL));
ALTER TABLE account ADD CONSTRAINT account_holder_tckn_index_length_ck CHECK (octet_length(holder_tckn_index) = 32);
CREATE INDEX account_holder_tckn_index_ix ON account (holder_tckn_index);

ALTER TABLE outbox_event DROP COLUMN payload;
ALTER TABLE outbox_event ALTER COLUMN payload_ciphertext SET NOT NULL;

-- DROP COLUMN only hides a column, and V9's updates left the old row versions behind: both still hold the plaintext
-- in the table files. Rewriting the tables keeps only live rows and nulls dropped columns. It locks the tables for
-- the duration, which is short here; WAL and backups taken before keep the plaintext until they expire (ADR-0014).
CLUSTER account USING account_pkey;
ALTER TABLE account SET WITHOUT CLUSTER;
CLUSTER outbox_event USING outbox_event_pkey;
ALTER TABLE outbox_event SET WITHOUT CLUSTER;
