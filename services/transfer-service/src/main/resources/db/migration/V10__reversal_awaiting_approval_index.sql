-- The oldest reversal waiting for a checker is read at every metrics scrape (ADR-0018); few reversals wait at any time.
CREATE INDEX transfer_reversal_pending_approval_ix ON transfer_reversal (requested_at) WHERE status = 'PENDING_APPROVAL';
