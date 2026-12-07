package io.github.egeozdemirr.corebank.transfer.application;

/** Why a transfer or a reversal was put on its review queue. */
public enum ReviewReason {
    /**
     * account-service already holds a posting under this transfer's id with different content. Retrying cannot
     * help: the transfer stays APPROVED and is never retried automatically (ADR-0004, ADR-0005).
     */
    POSTING_ID_CONFLICT,

    /**
     * The posting outcome stayed unknown through every recovery attempt. The transfer stays APPROVED with its limit
     * reserved; a human has to find out from account-service whether the money moved.
     */
    RECOVERY_EXHAUSTED,

    /**
     * account-service reports the transfer's posting as already reversed under another reversal id. With one active
     * reversal per transfer that points to a bug or a reversal outside transfer-service: the reversal stays APPROVED,
     * the transfer POSTED, and a human checks the ledger (ADR-0016).
     */
    POSTING_ALREADY_REVERSED
}
