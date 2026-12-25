package io.github.egeozdemirr.corebank.itgc.support;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.record.TimestampType;

/** Events as P1 and the monitoring publish them, valid against their contracts whatever they say. */
public final class TestEvents {

    public static final String OCCURRED_AT = "2026-12-20T09:00:00Z";
    /** Synthetic, and in every transfer event: none of it may ever be stored or logged here. */
    public static final String BENEFICIARY = "Zeynep Sentetik";
    private static final String ACCOUNT = "11111111-1111-4111-8111-111111111111";

    private static final String RETENTION_JOB = "system:aml-case-retention";
    private static final int PARTITION = 2;
    private static final long OFFSET = 5;

    private TestEvents() {
    }

    /** A transfer that needed a checker exactly if it has one. */
    public static String posted(UUID transferId, String maker, String checker) {
        return posted(transferId, maker, checker, checker != null);
    }

    public static String posted(UUID transferId, String maker, String checker, boolean approvalRequired) {
        return postedWith(transferId, maker, checker, """
                , "approvalRequired": %s, "approvalPolicyVersion": 1""".formatted(approvalRequired));
    }

    /** As before 2026-12-25, when the event did not say whether a checker was needed. */
    public static String postedWithoutApprovalDecision(UUID transferId, String maker, String checker) {
        return postedWith(transferId, maker, checker, "");
    }

    private static String postedWith(UUID transferId, String maker, String checker, String approval) {
        return envelope("TransferPosted", maker, transfer(transferId, maker, checker) + """
                , "postingId": "%s", "postedAt": "%s\"""".formatted(UUID.randomUUID(), OCCURRED_AT) + approval);
    }

    /** A transfer that two people made, whose reversal the given people asked for and checked. */
    public static String reversed(UUID reversalId, String requester, String checker) {
        return envelope("TransferReversed", checker, transfer(UUID.randomUUID(), "maker", "checker") + """
                , "reversalId": "%s", "reasonCode": "WRONG_AMOUNT", "reversalRequesterUserId": "%s",
                "reversalCheckerUserId": "%s", "postingId": "%s", "reversedAt": "%s\""""
                .formatted(reversalId, requester, checker, reversalId, OCCURRED_AT));
    }

    /** The first step of a case, by the analyst who opened it. */
    public static String caseOpened(UUID caseId, String analyst) {
        return envelope("AmlCaseChanged", analyst, """
                "caseId": "%s", "accountId": "%s", "customerId": null, "version": 1, "action": "OPENED",
                "status": "OPEN", "alertIds": ["%s"], "reasonCode": null, "openedBy": "%s", "assignedTo": null,
                "outcome": null, "proposedBy": null, "closedBy": null"""
                .formatted(caseId, ACCOUNT, UUID.randomUUID(), analyst));
    }

    /** The second step, which closes it at once. */
    public static String caseClosed(UUID caseId, String proposer, String approver) {
        return caseClosed(caseId, proposer, approver, Instant.parse(OCCURRED_AT));
    }

    public static String caseClosed(UUID caseId, String proposer, String approver, Instant closedAt) {
        return envelope("AmlCaseChanged", approver, closedAt, """
                "caseId": "%s", "accountId": "%s", "customerId": null, "version": 2, "action": "CLOSED",
                "status": "CLOSED", "alertIds": [], "reasonCode": "EXPECTED_ACTIVITY", "openedBy": "opener",
                "assignedTo": "%s", "outcome": "FALSE_POSITIVE", "proposedBy": "%s", "closedBy": "%s\""""
                .formatted(caseId, ACCOUNT, proposer, proposer, approver));
    }

    /** An analyst dismissed an alert, and no supervisor has to review it. */
    public static String alertDismissed(UUID alertId, Instant dismissedAt) {
        return envelope("AmlAlertTriaged", "analyst", dismissedAt, """
                "alertId": "%s", "accountId": "%s", "decision": "DISMISSED", "reasonCode": "EXPECTED_ACTIVITY",
                "sampledForReview": false, "dismissedBy": "analyst", "dismissedAt": "%s", "reviewedBy": null,
                "reviewedAt": null""".formatted(alertId, ACCOUNT, dismissedAt));
    }

    public static String caseRecordDeleted(UUID caseId, Instant decidedAt, Instant deletedAt) {
        return recordDeleted("CASE", "\"" + caseId + "\"", "null", decidedAt, deletedAt);
    }

    public static String dismissalRecordDeleted(UUID alertId, Instant decidedAt, Instant deletedAt) {
        return recordDeleted("DISMISSED_ALERT", "null", "\"" + alertId + "\"", decidedAt, deletedAt);
    }

    /** The key of one part, NOTES or PARTIES, of a false positive's evidence pack. */
    public static String keyDestroyed(UUID caseId, String part, Instant closedAt, Instant destroyedAt) {
        return envelope("AmlEvidenceKeyDestroyed", RETENTION_JOB, destroyedAt, """
                "caseId": "%s", "accountId": "%s", "part": "%s", "outcome": "FALSE_POSITIVE", "closedAt": "%s",
                "destroyedAt": "%s\"""".formatted(caseId, ACCOUNT, part, closedAt, destroyedAt));
    }

    private static String recordDeleted(String type, String caseId, String alertId, Instant decidedAt,
                                        Instant deletedAt) {
        return envelope("AmlCaseRecordDeleted", RETENTION_JOB, deletedAt, """
                "recordType": "%s", "caseId": %s, "alertId": %s, "accountId": "%s", "decidedAt": "%s",
                "deletedAt": "%s\"""".formatted(type, caseId, alertId, ACCOUNT, decidedAt, deletedAt));
    }

    /** The event as a consumer gets it, somewhere in its topic. */
    public static ConsumerRecord<String, String> message(EventCatalog definition, String event) {
        return new ConsumerRecord<>(definition.topic(), PARTITION, OFFSET, 0, TimestampType.CREATE_TIME,
                ConsumerRecord.NULL_SIZE, ConsumerRecord.NULL_SIZE, ACCOUNT, event, new RecordHeaders(),
                Optional.empty());
    }

    private static String transfer(UUID transferId, String maker, String checker) {
        return """
                "transferId": "%s", "sourceAccountId": "%s", "sourceIban": "TR409999900000000000000042",
                "targetAccountId": "22222222-2222-4222-8222-222222222222",
                "targetIban": "TR409999900000000000000042", "beneficiaryName": "%s",
                "amount": {"amount": "10.00", "currency": "TRY"}, "channel": "BRANCH", "makerUserId": "%s",
                "checkerUserId": %s""".formatted(transferId, ACCOUNT, BENEFICIARY, maker,
                checker == null ? "null" : "\"" + checker + "\"");
    }

    private static String envelope(String type, String actor, String payload) {
        return envelope(type, actor, Instant.parse(OCCURRED_AT), payload);
    }

    private static String envelope(String type, String actor, Instant occurredAt, String payload) {
        return """
                {"eventId": "%s", "eventType": "%s", "schemaVersion": 1, "occurredAt": "%s", "correlationId": "%s",
                 "actorUserId": "%s", "payload": {%s}}"""
                .formatted(UUID.randomUUID(), type, occurredAt, UUID.randomUUID(), actor, payload);
    }
}
