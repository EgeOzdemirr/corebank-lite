-- Lists of transfers and reversals, newest first, with and without a status (the panel's queues and history).
CREATE INDEX transfer_requested_ix ON transfer (requested_at DESC, id DESC);
CREATE INDEX transfer_status_requested_ix ON transfer (status, requested_at DESC, id DESC);
CREATE INDEX transfer_reversal_requested_ix ON transfer_reversal (requested_at DESC, id DESC);
CREATE INDEX transfer_reversal_status_requested_ix ON transfer_reversal (status, requested_at DESC, id DESC);
