-- A reversal is a new posting that moves a transfer's money back (ADR-0009); the original posting stays untouched
-- (ADR-0002). The header names the posting it reverses, and the unique constraint allows one reversal per posting,
-- also against two concurrent reversal requests with different ids.
ALTER TABLE posting
    ADD COLUMN reverses_posting_id UUID REFERENCES posting (id);

ALTER TABLE posting
    ADD CONSTRAINT posting_reversed_once_uk UNIQUE (reverses_posting_id);

-- Exactly the REVERSAL postings name an original, and never themselves.
ALTER TABLE posting
    ADD CONSTRAINT posting_reversal_names_original_ck
        CHECK ((posting_type = 'REVERSAL') = (reverses_posting_id IS NOT NULL) AND reverses_posting_id <> id);
