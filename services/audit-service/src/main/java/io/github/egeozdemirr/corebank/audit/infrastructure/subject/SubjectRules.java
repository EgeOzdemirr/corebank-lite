package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import static io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType.ACCOUNT;
import static io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType.ALERT;
import static io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType.CASE;
import static io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType.CUSTOMER;
import static io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType.TRANSFER;
import static io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType.WHITELIST_ENTRY;
import static java.util.Map.entry;

import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import java.util.Map;
import java.util.Optional;

/**
 * Which fields of which event's payload name a subject (ADR-0039). Written out per event type, never guessed from a
 * field's name: the {@code accountId} of an access review is a login, not a bank account. Every event type has an
 * entry, an empty one if it is about none of the subjects; SubjectRulesTest fails for a type or an id field nobody
 * decided on.
 *
 * <p>A changed entry finds other records than before, so it needs a new {@link #VERSION}, which builds the index again.
 */
final class SubjectRules {

    static final int VERSION = 2;

    private static final String ACCOUNT_ID = "accountId";
    private static final String ACCOUNT_IDS = "accountIds";
    private static final String CUSTOMER_ID = "customerId";
    private static final String TRANSFER_ID = "transferId";
    private static final String TRANSFER_IDS = "transferIds";
    private static final String ALERT_ID = "alertId";
    private static final String CASE_ID = "caseId";
    private static final String WHITELIST_ENTRY_ID = "whitelistEntryId";

    private static final Map<String, SubjectType> NONE = Map.of();
    private static final Map<String, SubjectType> TRANSFER_AND_ACCOUNTS = Map.of(
            TRANSFER_ID, TRANSFER, "sourceAccountId", ACCOUNT, "targetAccountId", ACCOUNT);
    private static final Map<String, SubjectType> CONSENT = Map.of(CUSTOMER_ID, CUSTOMER);
    private static final Map<String, SubjectType> CASE_AND_ACCOUNT = Map.of(CASE_ID, CASE, ACCOUNT_ID, ACCOUNT);

    static final Map<String, Map<String, SubjectType>> FIELDS_BY_EVENT_TYPE = Map.ofEntries(
            entry("AccountOpened", Map.of(ACCOUNT_ID, ACCOUNT, CUSTOMER_ID, CUSTOMER)),
            entry("AccountViewed", Map.of(ACCOUNT_IDS, ACCOUNT)),
            entry("TransferRequested", TRANSFER_AND_ACCOUNTS),
            entry("TransferApproved", TRANSFER_AND_ACCOUNTS),
            entry("TransferPosted", TRANSFER_AND_ACCOUNTS),
            entry("TransferFailed", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversalRequested", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversalApproved", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversalRejected", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversed", TRANSFER_AND_ACCOUNTS),
            entry("TransferViewed", Map.of(TRANSFER_IDS, TRANSFER)),
            entry("ConsentGranted", Map.of(CUSTOMER_ID, CUSTOMER, ACCOUNT_IDS, ACCOUNT)),
            entry("ConsentClosed", CONSENT),
            entry("AccountInformationRead", Map.of(CUSTOMER_ID, CUSTOMER, ACCOUNT_IDS, ACCOUNT)),
            entry("PaymentInitiated",
                    Map.of(CUSTOMER_ID, CUSTOMER, "debtorAccountId", ACCOUNT, TRANSFER_ID, TRANSFER)),
            entry("PaymentClosed", Map.of(CUSTOMER_ID, CUSTOMER, "debtorAccountId", ACCOUNT)),
            entry("AmlAlertRaised", Map.of(ALERT_ID, ALERT, ACCOUNT_ID, ACCOUNT, TRANSFER_IDS, TRANSFER)),
            entry("AmlMatchSuppressed", Map.of(ALERT_ID, ALERT, ACCOUNT_ID, ACCOUNT, TRANSFER_IDS, TRANSFER,
                    WHITELIST_ENTRY_ID, WHITELIST_ENTRY)),
            entry("AmlAlertTriaged", Map.of(ALERT_ID, ALERT, ACCOUNT_ID, ACCOUNT)),
            entry("AmlCaseChanged",
                    Map.of(CASE_ID, CASE, ACCOUNT_ID, ACCOUNT, CUSTOMER_ID, CUSTOMER, "alertIds", ALERT)),
            entry("AmlCaseRecordDeleted", Map.of(CASE_ID, CASE, ALERT_ID, ALERT, ACCOUNT_ID, ACCOUNT)),
            entry("AmlEvidencePackGenerated", CASE_AND_ACCOUNT),
            entry("AmlEvidenceKeyRevealed", CASE_AND_ACCOUNT),
            entry("AmlEvidenceKeyDestroyed", CASE_AND_ACCOUNT),
            entry("AmlPartyNameRefused", Map.of(ALERT_ID, ALERT, CASE_ID, CASE)),
            entry("AmlPersonalDataRevealed",
                    Map.of(CASE_ID, CASE, ALERT_ID, ALERT, TRANSFER_ID, TRANSFER, ACCOUNT_ID, ACCOUNT)),
            entry("AmlViewed", Map.of("alertIds", ALERT, "caseIds", CASE, ACCOUNT_IDS, ACCOUNT,
                    "customerIds", CUSTOMER, "whitelistEntryIds", WHITELIST_ENTRY)),
            entry("AmlWhitelistEntryChanged",
                    Map.of(WHITELIST_ENTRY_ID, WHITELIST_ENTRY, ACCOUNT_ID, ACCOUNT, ALERT_ID, ALERT)),
            entry("AmlWhitelistNoteRevealed", Map.of(WHITELIST_ENTRY_ID, WHITELIST_ENTRY)),
            entry("AccessRefused", NONE),
            entry("AccessReviewChanged", NONE),
            entry("ItgcControlRunCompleted", NONE),
            entry("ItgcEvidencePackGenerated", NONE),
            entry("ItgcEvidenceKeyRevealed", NONE),
            entry("ItgcEvidenceKeyDestroyed", NONE),
            entry("IdentityUserEvent", NONE),
            entry("IdentityAdministrationEvent", NONE),
            entry("IdentityEventsMissing", NONE),
            entry("AuditRecordsRead", Map.of("filterAccountId", ACCOUNT, "filterTransferId", TRANSFER,
                    "filterCustomerId", CUSTOMER, "filterAlertId", ALERT, "filterCaseId", CASE,
                    "filterWhitelistEntryId", WHITELIST_ENTRY)),
            entry("AuditPayloadKeyDestroyed", NONE),
            entry("AuditSubjectIndexBuilt", NONE));

    private SubjectRules() {
    }

    /** The payload fields that name a subject, or empty for an event type without a rule. */
    static Optional<Map<String, SubjectType>> fieldsOf(String eventType) {
        return Optional.ofNullable(FIELDS_BY_EVENT_TYPE.get(eventType));
    }
}
