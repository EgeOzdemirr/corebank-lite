package io.github.egeozdemirr.corebank.transfer.domain.reversal;

/**
 * Why a transfer is reversed (ADR-0016). A fixed list instead of free text, so no personal data travels with a
 * reversal and P4 can count reversals per reason. The names are the published {@code reasonCode} values.
 */
public enum ReversalReason {
    /** The same payment was made twice. */
    DUPLICATE_TRANSFER,
    /** The amount was wrong; the full transfer is reversed and made again with the right amount. */
    WRONG_AMOUNT,
    /** The money went to the wrong beneficiary. */
    WRONG_BENEFICIARY,
    /** The transfer is suspected to be fraudulent. */
    FRAUD_SUSPECTED,
    /** The customer asked for it, for example after a cancelled purchase. */
    CUSTOMER_REQUEST
}
