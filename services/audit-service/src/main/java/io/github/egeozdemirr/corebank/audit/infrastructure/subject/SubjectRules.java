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

    static final int VERSION = 1;

    private static final Map<String, SubjectType> NONE = Map.of();
    private static final Map<String, SubjectType> TRANSFER_AND_ACCOUNTS = Map.of(
            "transferId", TRANSFER, "sourceAccountId", ACCOUNT, "targetAccountId", ACCOUNT);
    private static final Map<String, SubjectType> CONSENT = Map.of("customerId", CUSTOMER);
    private static final Map<String, SubjectType> CASE_AND_ACCOUNT = Map.of("caseId", CASE, "accountId", ACCOUNT);

    static final Map<String, Map<String, SubjectType>> FIELDS_BY_EVENT_TYPE = Map.ofEntries(
            entry("AccountOpened", Map.of("accountId", ACCOUNT, "customerId", CUSTOMER)),
            entry("AccountViewed", Map.of("accountIds", ACCOUNT)),
            entry("TransferRequested", TRANSFER_AND_ACCOUNTS),
            entry("TransferApproved", TRANSFER_AND_ACCOUNTS),
            entry("TransferPosted", TRANSFER_AND_ACCOUNTS),
            entry("TransferFailed", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversalRequested", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversalApproved", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversalRejected", TRANSFER_AND_ACCOUNTS),
            entry("TransferReversed", TRANSFER_AND_ACCOUNTS),
            entry("TransferViewed", Map.of("transferIds", TRANSFER)),
            entry("ConsentGranted", Map.of("customerId", CUSTOMER, "accountIds", ACCOUNT)),
            entry("ConsentClosed", CONSENT),
            entry("AccountInformationRead", Map.of("customerId", CUSTOMER, "accountIds", ACCOUNT)),
            entry("PaymentInitiated",
                    Map.of("customerId", CUSTOMER, "debtorAccountId", ACCOUNT, "transferId", TRANSFER)),
            entry("PaymentClosed", Map.of("customerId", CUSTOMER, "debtorAccountId", ACCOUNT)),
            entry("AmlAlertRaised", Map.of("alertId", ALERT, "accountId", ACCOUNT, "transferIds", TRANSFER)),
            entry("AmlMatchSuppressed", Map.of("alertId", ALERT, "accountId", ACCOUNT, "transferIds", TRANSFER,
                    "whitelistEntryId", WHITELIST_ENTRY)),
            entry("AmlAlertTriaged", Map.of("alertId", ALERT, "accountId", ACCOUNT)),
            entry("AmlCaseChanged",
                    Map.of("caseId", CASE, "accountId", ACCOUNT, "customerId", CUSTOMER, "alertIds", ALERT)),
            entry("AmlCaseRecordDeleted", Map.of("caseId", CASE, "alertId", ALERT, "accountId", ACCOUNT)),
            entry("AmlEvidencePackGenerated", CASE_AND_ACCOUNT),
            entry("AmlEvidenceKeyRevealed", CASE_AND_ACCOUNT),
            entry("AmlEvidenceKeyDestroyed", CASE_AND_ACCOUNT),
            entry("AmlPartyNameRefused", Map.of("alertId", ALERT, "caseId", CASE)),
            entry("AmlPersonalDataRevealed",
                    Map.of("caseId", CASE, "alertId", ALERT, "transferId", TRANSFER, "accountId", ACCOUNT)),
            entry("AmlViewed", Map.of("alertIds", ALERT, "caseIds", CASE, "accountIds", ACCOUNT,
                    "customerIds", CUSTOMER, "whitelistEntryIds", WHITELIST_ENTRY)),
            entry("AmlWhitelistEntryChanged",
                    Map.of("whitelistEntryId", WHITELIST_ENTRY, "accountId", ACCOUNT, "alertId", ALERT)),
            entry("AmlWhitelistNoteRevealed", Map.of("whitelistEntryId", WHITELIST_ENTRY)),
            entry("AccessRefused", NONE),
            entry("AccessReviewChanged", NONE),
            entry("ItgcControlRunCompleted", NONE),
            entry("ItgcEvidencePackGenerated", NONE),
            entry("ItgcEvidenceKeyRevealed", NONE),
            entry("ItgcEvidenceKeyDestroyed", NONE),
            entry("IdentityUserEvent", NONE),
            entry("IdentityAdministrationEvent", NONE),
            entry("IdentityEventsMissing", NONE),
            entry("AuditRecordsRead", NONE),
            entry("AuditSubjectIndexBuilt", NONE));

    private SubjectRules() {
    }

    /** The payload fields that name a subject, or empty for an event type without a rule. */
    static Optional<Map<String, SubjectType>> fieldsOf(String eventType) {
        return Optional.ofNullable(FIELDS_BY_EVENT_TYPE.get(eventType));
    }
}
