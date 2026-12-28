-- The check of the index by subject reads it in the order of the chain, page by page (ADR-0039); the primary key serves
-- the search, which starts from a subject.
CREATE INDEX audit_record_subject_sequence_ix ON audit_record_subject (generation, sequence_number);
