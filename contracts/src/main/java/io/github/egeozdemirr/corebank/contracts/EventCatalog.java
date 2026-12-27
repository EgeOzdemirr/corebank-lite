package io.github.egeozdemirr.corebank.contracts;

/**
 * Single source of truth for every published event: its type, schema version, topic and schema file.
 *
 * <p>Topic names carry the schema version so that a breaking change opens a new topic while consumers of the old
 * one keep running. Producers use the account id as the partition key so that one account's events stay ordered;
 * consent events, which cover several accounts, use the customer id, reads under a consent the consent's id (ADR-0026),
 * the results of the IT general controls, which are about no account, the control's id (ADR-0033), and requests the
 * gateway refused the user's id (ADR-0036).
 */
public enum EventCatalog {

    ACCOUNT_OPENED_V1("AccountOpened", 1, "banking.accounts.opened.v1", "accounts/account-opened.v1.json"),
    /** Keyed by whoever looked: a page of the list is about many accounts (ADR-0037). */
    ACCOUNT_VIEWED_V1("AccountViewed", 1, "banking.accounts.viewed.v1", "accounts/account-viewed.v1.json"),
    TRANSFER_REQUESTED_V1("TransferRequested", 1, "banking.transfers.requested.v1",
            "transfers/transfer-requested.v1.json"),
    TRANSFER_APPROVED_V1("TransferApproved", 1, "banking.transfers.approved.v1", "transfers/transfer-approved.v1.json"),
    TRANSFER_POSTED_V1("TransferPosted", 1, "banking.transfers.posted.v1", "transfers/transfer-posted.v1.json"),
    TRANSFER_FAILED_V1("TransferFailed", 1, "banking.transfers.failed.v1", "transfers/transfer-failed.v1.json"),
    TRANSFER_REVERSAL_REQUESTED_V1("TransferReversalRequested", 1, "banking.transfers.reversal-requested.v1",
            "transfers/transfer-reversal-requested.v1.json"),
    TRANSFER_REVERSAL_APPROVED_V1("TransferReversalApproved", 1, "banking.transfers.reversal-approved.v1",
            "transfers/transfer-reversal-approved.v1.json"),
    TRANSFER_REVERSAL_REJECTED_V1("TransferReversalRejected", 1, "banking.transfers.reversal-rejected.v1",
            "transfers/transfer-reversal-rejected.v1.json"),
    TRANSFER_REVERSED_V1("TransferReversed", 1, "banking.transfers.reversed.v1", "transfers/transfer-reversed.v1.json"),
    /** Keyed by whoever looked, like {@link #ACCOUNT_VIEWED_V1} (ADR-0037). */
    TRANSFER_VIEWED_V1("TransferViewed", 1, "banking.transfers.viewed.v1", "transfers/transfer-viewed.v1.json"),
    /** Keyed by the customer, not an account: one consent covers several accounts (ADR-0026). */
    CONSENT_GRANTED_V1("ConsentGranted", 1, "banking.consents.granted.v1", "consents/consent-granted.v1.json"),
    CONSENT_CLOSED_V1("ConsentClosed", 1, "banking.consents.closed.v1", "consents/consent-closed.v1.json"),
    /** Keyed by the consent, the one id every read has: a refused read may know no customer (ADR-0026). */
    ACCOUNT_INFORMATION_READ_V1("AccountInformationRead", 1, "banking.consents.account-information-read.v1",
            "consents/account-information-read.v1.json"),
    /** Keyed by the debtor account, like every event about money leaving an account (ADR-0026). */
    PAYMENT_INITIATED_V1("PaymentInitiated", 1, "banking.payments.initiated.v1", "payments/payment-initiated.v1.json"),
    PAYMENT_CLOSED_V1("PaymentClosed", 1, "banking.payments.closed.v1", "payments/payment-closed.v1.json"),
    /**
     * P4's own event, keyed by the account the alert is about (ADR-0028): identifiers, the rule's version, facts and
     * score only.
     */
    AML_ALERT_RAISED_V1("AmlAlertRaised", 1, "banking.aml.alerts.v1", "aml/aml-alert-raised.v1.json"),
    /** Its topic is compacted: a sanctions whitelist entry's latest state stays (ADR-0031). */
    AML_WHITELIST_ENTRY_CHANGED_V1("AmlWhitelistEntryChanged", 1, "banking.aml.whitelist.v1",
            "aml/aml-whitelist-entry-changed.v1.json"),
    AML_WHITELIST_NOTE_REVEALED_V1("AmlWhitelistNoteRevealed", 1, "banking.aml.whitelist-note-revealed.v1",
            "aml/aml-whitelist-note-revealed.v1.json"),
    AML_MATCH_SUPPRESSED_V1("AmlMatchSuppressed", 1, "banking.aml.suppressions.v1",
            "aml/aml-match-suppressed.v1.json"),
    AML_ALERT_TRIAGED_V1("AmlAlertTriaged", 1, "banking.aml.alert-triage.v1", "aml/aml-alert-triaged.v1.json"),
    AML_CASE_CHANGED_V1("AmlCaseChanged", 1, "banking.aml.cases.v1", "aml/aml-case-changed.v1.json"),
    AML_PERSONAL_DATA_REVEALED_V1("AmlPersonalDataRevealed", 1, "banking.aml.personal-data-revealed.v1",
            "aml/aml-personal-data-revealed.v1.json"),
    AML_EVIDENCE_PACK_GENERATED_V1("AmlEvidencePackGenerated", 1, "banking.aml.evidence-pack-generated.v1",
            "aml/aml-evidence-pack-generated.v1.json"),
    AML_EVIDENCE_KEY_REVEALED_V1("AmlEvidenceKeyRevealed", 1, "banking.aml.evidence-key-revealed.v1",
            "aml/aml-evidence-key-revealed.v1.json"),
    AML_EVIDENCE_KEY_DESTROYED_V1("AmlEvidenceKeyDestroyed", 1, "banking.aml.evidence-key-destroyed.v1",
            "aml/aml-evidence-key-destroyed.v1.json"),
    AML_CASE_RECORD_DELETED_V1("AmlCaseRecordDeleted", 1, "banking.aml.case-record-deleted.v1",
            "aml/aml-case-record-deleted.v1.json"),
    AML_PARTY_NAME_REFUSED_V1("AmlPartyNameRefused", 1, "banking.aml.party-name-refused.v1",
            "aml/aml-party-name-refused.v1.json"),
    /** Keyed by whoever looked, like {@link #ACCOUNT_VIEWED_V1} (ADR-0038). */
    AML_VIEWED_V1("AmlViewed", 1, "banking.aml.viewed.v1", "aml/aml-viewed.v1.json"),
    /** Keyed by the control, so that one control's results stay in order (ADR-0033). */
    ITGC_CONTROL_RUN_COMPLETED_V1("ItgcControlRunCompleted", 1, "banking.itgc.control-run.v1",
            "itgc/itgc-control-run-completed.v1.json"),
    /** Keyed by the review, so that its opening comes before its decisions (ADR-0033). */
    ACCESS_REVIEW_CHANGED_V1("AccessReviewChanged", 1, "banking.itgc.access-review.v1",
            "itgc/access-review-changed.v1.json"),
    /** What happens to the evidence packs of the IT general controls, keyed by the pack (ADR-0034). */
    ITGC_EVIDENCE_PACK_GENERATED_V1("ItgcEvidencePackGenerated", 1, "banking.itgc.evidence-pack-generated.v1",
            "itgc/itgc-evidence-pack-generated.v1.json"),
    ITGC_EVIDENCE_KEY_REVEALED_V1("ItgcEvidenceKeyRevealed", 1, "banking.itgc.evidence-key-revealed.v1",
            "itgc/itgc-evidence-key-revealed.v1.json"),
    ITGC_EVIDENCE_KEY_DESTROYED_V1("ItgcEvidenceKeyDestroyed", 1, "banking.itgc.evidence-key-destroyed.v1",
            "itgc/itgc-evidence-key-destroyed.v1.json"),
    /** What the gateway refused, keyed by the user, or by the path template if no valid token named one (ADR-0036). */
    ACCESS_REFUSED_V1("AccessRefused", 1, "banking.access.refused.v1", "access/access-refused.v1.json");

    /** Base of every schema {@code $id}; schemas are packaged on the classpath under {@link #SCHEMA_CLASSPATH_ROOT}. */
    public static final String SCHEMA_ID_BASE = "https://egeozdemirr.github.io/corebank-lite/schemas/";
    public static final String SCHEMA_CLASSPATH_ROOT = "schemas/";

    private final String eventType;
    private final int schemaVersion;
    private final String topic;
    private final String schemaPath;

    EventCatalog(String eventType, int schemaVersion, String topic, String schemaPath) {
        this.eventType = eventType;
        this.schemaVersion = schemaVersion;
        this.topic = topic;
        this.schemaPath = schemaPath;
    }

    public String eventType() {
        return eventType;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public String topic() {
        return topic;
    }

    /** Path of the schema relative to {@link #SCHEMA_CLASSPATH_ROOT}. */
    public String schemaPath() {
        return schemaPath;
    }

    public String schemaId() {
        return SCHEMA_ID_BASE + schemaPath;
    }
}
