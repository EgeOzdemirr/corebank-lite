package io.github.egeozdemirr.corebank.aml.domain.casework;

/** Why an analyst dismisses an alert without a case (ADR-0032, K10); the note says how that was established. */
public enum DismissalReason {
    /** Fits what is known about the customer, such as a salary run or a seasonal trade. */
    EXPECTED_ACTIVITY,
    KNOWN_COUNTERPARTY,
    /** The same activity was examined under another alert. */
    ALREADY_REVIEWED,
    DATA_ERROR
}
