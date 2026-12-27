package io.github.egeozdemirr.corebank.contracts;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.contracts.events.access.AccessRefusedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.access.AccessRefusedV1;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountOpenedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountOpenedV1;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountViewedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.accounts.AccountViewedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertRaisedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertRaisedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertTriagedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlAlertTriagedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseChangedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseChangedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseRecordDeletedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlCaseRecordDeletedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyDestroyedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyDestroyedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidenceKeyRevealedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidencePackGeneratedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlEvidencePackGeneratedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlMatchSuppressedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlMatchSuppressedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPartyNameRefusedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPartyNameRefusedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPersonalDataRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlPersonalDataRevealedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlViewedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlViewedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistNoteRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistNoteRevealedV1;
import io.github.egeozdemirr.corebank.contracts.events.common.MonetaryAmountV1;
import io.github.egeozdemirr.corebank.contracts.events.common.TransferDetailsV1;
import io.github.egeozdemirr.corebank.contracts.events.common.TransferReversalDetailsV1;
import io.github.egeozdemirr.corebank.contracts.events.common.TransferReversalDetailsV1.ReasonCode;
import io.github.egeozdemirr.corebank.contracts.events.consents.AccountInformationReadPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.AccountInformationReadV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentClosedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentClosedV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentGrantedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.ConsentGrantedV1;
import io.github.egeozdemirr.corebank.contracts.events.consents.Scope;
import io.github.egeozdemirr.corebank.contracts.events.itgc.AccessReviewChangedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.AccessReviewChangedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcControlRunCompletedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcControlRunCompletedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyDestroyedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyDestroyedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyRevealedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidenceKeyRevealedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidencePackGeneratedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.ItgcEvidencePackGeneratedV1;
import io.github.egeozdemirr.corebank.contracts.events.itgc.UnavailableTestV1;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentClosedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentClosedV1;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentInitiatedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.payments.PaymentInitiatedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferApprovedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferApprovedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferFailedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferFailedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferPostedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferPostedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferRequestedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferRequestedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalApprovedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalApprovedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRejectedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRejectedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRequestedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversalRequestedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferReversedV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferViewedPayloadV1;
import io.github.egeozdemirr.corebank.contracts.events.transfers.TransferViewedV1;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

class EventSchemaConformanceTest {

    private static final Instant NOW = Instant.parse("2026-10-06T10:15:30Z");
    private static final String SOURCE_IBAN = "TR809999900000000000000001";
    private static final String TARGET_IBAN = "TR539999900000000000000002";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final ContractSchemaValidator validator = new ContractSchemaValidator();

    @Test
    void accountOpened_generatedDto_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(accountOpened());

        assertThat(validator.validate(EventCatalog.ACCOUNT_OPENED_V1, json)).isEmpty();
    }

    @Test
    void transferApproved_belowThresholdWithoutChecker_conformsToSchema() {
        TransferApprovedV1 event = transferApproved().withPayload(approvedPayload().withCheckerUserId(null));

        String json = jsonMapper.writeValueAsString(event);

        assertThat(json).contains("\"checkerUserId\":null");
        assertThat(validator.validate(EventCatalog.TRANSFER_APPROVED_V1, json)).isEmpty();
    }

    @Test
    void transferApproved_withChecker_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(transferApproved());

        assertThat(validator.validate(EventCatalog.TRANSFER_APPROVED_V1, json)).isEmpty();
    }

    @Test
    void transferPosted_generatedDto_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(transferPosted());

        assertThat(validator.validate(EventCatalog.TRANSFER_POSTED_V1, json)).isEmpty();
    }

    @Test
    void transferRequested_aboveThreshold_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(transferRequested(true));

        assertThat(json).contains("\"approvalRequired\":true").contains("\"checkerUserId\":null");
        assertThat(validator.validate(EventCatalog.TRANSFER_REQUESTED_V1, json)).isEmpty();
    }

    @Test
    void transferRequested_belowThreshold_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(transferRequested(false));

        assertThat(validator.validate(EventCatalog.TRANSFER_REQUESTED_V1, json)).isEmpty();
    }

    @Test
    void transferRequested_withChecker_isRejected() {
        TransferRequestedV1 event = transferRequested(true);
        event.getPayload().setCheckerUserId("checker-1");

        String json = jsonMapper.writeValueAsString(event);

        assertThat(validator.validate(EventCatalog.TRANSFER_REQUESTED_V1, json)).isNotEmpty();
    }

    @Test
    void transferRequested_withoutApprovalFlag_isRejected() {
        TransferRequestedV1 event = transferRequested(true);
        event.getPayload().setApprovalRequired(null);

        String json = jsonMapper.writeValueAsString(event);

        assertThat(validator.validate(EventCatalog.TRANSFER_REQUESTED_V1, json)).isNotEmpty();
    }

    @Test
    void transferFailed_generatedDto_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(transferFailed("INSUFFICIENT_FUNDS"));

        assertThat(validator.validate(EventCatalog.TRANSFER_FAILED_V1, json)).isEmpty();
    }

    @Test
    void transferFailed_withFreeTextInsteadOfCode_isRejected() {
        String json = jsonMapper.writeValueAsString(transferFailed("Insufficient funds on TR80 9999 9000"));

        assertThat(validator.validate(EventCatalog.TRANSFER_FAILED_V1, json)).isNotEmpty();
    }

    @Test
    void transferFailed_withoutFailureCode_isRejected() {
        String json = jsonMapper.writeValueAsString(transferFailed(null));

        assertThat(validator.validate(EventCatalog.TRANSFER_FAILED_V1, json)).isNotEmpty();
    }

    @Test
    void transferReversalRequested_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(reversalRequested());

        assertThat(json).contains("\"reversalCheckerUserId\":null").contains("\"makerUserId\":\"maker-1\"");
        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1, json)).isEmpty();
    }

    @Test
    void transferReversalRequested_withChecker_isRejected() {
        TransferReversalRequestedV1 event = reversalRequested();
        event.getPayload().setReversalCheckerUserId("checker-2");

        String json = jsonMapper.writeValueAsString(event);

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1, json)).isNotEmpty();
    }

    @Test
    void transferReversalRequested_withoutReasonCode_isRejected() {
        TransferReversalRequestedV1 event = reversalRequested();
        event.getPayload().setReasonCode(null);

        String json = jsonMapper.writeValueAsString(event);

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1, json)).isNotEmpty();
    }

    /** Only the five codes of ADR-0016; free text could carry personal data. */
    @Test
    void transferReversal_withUnknownReasonCode_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(reversalRequested());
        ((ObjectNode) tree.get("payload")).put("reasonCode", "Customer Ayşe called, wrong IBAN");

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void transferReversalApproved_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(reversalApproved());

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_APPROVED_V1, json)).isEmpty();
    }

    @Test
    void transferReversalApproved_withoutChecker_isRejected() {
        TransferReversalApprovedV1 event = reversalApproved();
        event.getPayload().setReversalCheckerUserId(null);

        String json = jsonMapper.writeValueAsString(event);

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_APPROVED_V1, json)).isNotEmpty();
    }

    @Test
    void transferReversalRejected_byCheckerOrByTheLedger_conformsToSchema() {
        for (String code : new String[] {"REJECTED_BY_CHECKER", "INSUFFICIENT_FUNDS"}) {
            String json = jsonMapper.writeValueAsString(reversalRejected(code));

            assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_REJECTED_V1, json)).as(code).isEmpty();
        }
    }

    @Test
    void transferReversalRejected_withFreeTextInsteadOfCode_isRejected() {
        String json = jsonMapper.writeValueAsString(reversalRejected("Rejected, see e-mail from Mehmet"));

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_REJECTED_V1, json)).isNotEmpty();
    }

    @Test
    void transferReversed_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(reversed());

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSED_V1, json)).isEmpty();
    }

    @Test
    void transferReversed_withoutPostingId_isRejected() {
        TransferReversedV1 event = reversed();
        event.getPayload().setPostingId(null);

        String json = jsonMapper.writeValueAsString(event);

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSED_V1, json)).isNotEmpty();
    }

    @Test
    void transferReversal_withoutTheTransfersDetails_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(reversed());
        ((ObjectNode) tree.get("payload")).remove("targetAccountId");

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void transferReversal_withUnknownField_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(reversalApproved());
        ((ObjectNode) tree.get("payload")).put("partialAmount", "10.00");

        assertThat(validator.validate(EventCatalog.TRANSFER_REVERSAL_APPROVED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void consentGranted_generatedDto_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(consentGranted());

        assertThat(validator.validate(EventCatalog.CONSENT_GRANTED_V1, json)).isEmpty();
    }

    @Test
    void consentGranted_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(consentGranted());
        ((ObjectNode) tree.get("payload")).put("iban", SOURCE_IBAN);

        assertThat(validator.validate(EventCatalog.CONSENT_GRANTED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void consentGranted_withoutAccounts_isRejected() {
        ConsentGrantedV1 event = consentGranted();
        event.getPayload().setAccountIds(List.of());

        assertThat(validator.validate(EventCatalog.CONSENT_GRANTED_V1, jsonMapper.writeValueAsString(event)))
                .isNotEmpty();
    }

    @Test
    void consentClosed_generatedDto_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(consentClosed());

        assertThat(validator.validate(EventCatalog.CONSENT_CLOSED_V1, json)).isEmpty();
    }

    @Test
    void consentClosed_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(consentClosed());
        ((ObjectNode) tree.get("payload")).put("holderName", "Synthetic Holder");

        assertThat(validator.validate(EventCatalog.CONSENT_CLOSED_V1, tree.toString())).isNotEmpty();
    }

    /** A consent closes only from an open status: REJECTED or EXPIRED cannot be the status it was in before. */
    @Test
    void consentClosed_fromAFinalStatus_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(consentClosed());
        ((ObjectNode) tree.get("payload")).put("previousStatus", "REVOKED");

        assertThat(validator.validate(EventCatalog.CONSENT_CLOSED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void consentClosed_withUnknownReason_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(consentClosed());
        ((ObjectNode) tree.get("payload")).put("reason", "DELETED");

        assertThat(validator.validate(EventCatalog.CONSENT_CLOSED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void accountInformationRead_generatedDto_conformsToSchema() {
        assertThat(validate(accountInformationRead(UUID.randomUUID(), "SERVED"))).isEmpty();
        assertThat(validate(accountInformationRead(null, "CONSENT_NOT_FOUND"))).isEmpty();
    }

    /** Only a third party without such a consent reads about nobody; every other read names whose data it was. */
    @Test
    void accountInformationRead_namesTheCustomerUnlessTheConsentIsUnknown() {
        assertThat(validate(accountInformationRead(null, "SERVED"))).isNotEmpty();
        assertThat(validate(accountInformationRead(UUID.randomUUID(), "CONSENT_NOT_FOUND"))).isNotEmpty();
    }

    @Test
    void accountInformationRead_ofABalance_namesItsAccount() {
        AccountInformationReadV1 event = accountInformationRead(UUID.randomUUID(), "CONSENT_NOT_VALID");
        event.getPayload().setAccountIds(List.of());

        assertThat(validate(event)).isNotEmpty();
        event.getPayload().setResource(AccountInformationReadPayloadV1.Resource.ACCOUNTS);
        assertThat(validate(event)).isEmpty();
    }

    @Test
    void accountInformationRead_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(accountInformationRead(UUID.randomUUID(), "SERVED"));
        ((ObjectNode) tree.get("payload")).put("iban", TARGET_IBAN);

        assertThat(validator.validate(EventCatalog.ACCOUNT_INFORMATION_READ_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void paymentInitiated_generatedDto_conformsToSchema() {
        String json = jsonMapper.writeValueAsString(paymentInitiated());

        assertThat(validator.validate(EventCatalog.PAYMENT_INITIATED_V1, json)).isEmpty();
    }

    /** The payee stays in transfer-service's events; the payment's own events hold identifiers only (ADR-0026). */
    @Test
    void paymentInitiated_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(paymentInitiated());
        ((ObjectNode) tree.get("payload")).put("creditorIban", TARGET_IBAN);

        assertThat(validator.validate(EventCatalog.PAYMENT_INITIATED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void amlAlertRaised_generatedDto_conformsToSchema() {
        assertThat(validator.validate(EventCatalog.AML_ALERT_RAISED_V1,
                jsonMapper.writeValueAsString(amlAlertRaised()))).isEmpty();
    }

    /** P4's own events hold identifiers, rule versions, facts and scores only (ADR-0028). */
    @Test
    void amlAlertRaised_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(amlAlertRaised());
        ((ObjectNode) tree.get("payload")).put("beneficiaryName", "Ayşe Yılmaz");

        assertThat(validator.validate(EventCatalog.AML_ALERT_RAISED_V1, tree.toString())).isNotEmpty();
    }

    /** An alert always keeps the events that made its rule match. */
    @Test
    void amlAlertRaised_withoutTriggeringEvents_isRejected() {
        AmlAlertRaisedV1 event = amlAlertRaised();
        event.getPayload().setTriggeringEventIds(List.of());

        assertThat(validator.validate(EventCatalog.AML_ALERT_RAISED_V1,
                jsonMapper.writeValueAsString(event))).isNotEmpty();
    }

    @Test
    void amlAlertRaised_withAMalformedRuleOrDigest_isRejected() {
        AmlAlertRaisedV1 badRule = amlAlertRaised();
        badRule.getPayload().setRuleId("structuring");
        AmlAlertRaisedV1 badDigest = amlAlertRaised();
        badDigest.getPayload().setParameterDigest("ABC");

        assertThat(validator.validate(EventCatalog.AML_ALERT_RAISED_V1,
                jsonMapper.writeValueAsString(badRule))).isNotEmpty();
        assertThat(validator.validate(EventCatalog.AML_ALERT_RAISED_V1,
                jsonMapper.writeValueAsString(badDigest))).isNotEmpty();
    }

    @Test
    void amlWhitelistEvents_generatedDtos_conformToTheirSchemas() {
        assertThat(validator.validate(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1,
                jsonMapper.writeValueAsString(approvedWhitelistEntry()))).isEmpty();
        assertThat(validator.validate(EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1,
                jsonMapper.writeValueAsString(whitelistNoteRevealed()))).isEmpty();
        assertThat(validator.validate(EventCatalog.AML_MATCH_SUPPRESSED_V1,
                jsonMapper.writeValueAsString(matchSuppressed()))).isEmpty();
    }

    /** An approval names its approver and its end; a proposal has neither. */
    @Test
    void amlWhitelistEntryChanged_factsThatDoNotFitTheStatus_areRejected() {
        AmlWhitelistEntryChangedV1 approvedByNobody = approvedWhitelistEntry();
        approvedByNobody.getPayload().setDecidedBy(null);
        AmlWhitelistEntryChangedV1 decidedProposal = approvedWhitelistEntry();
        decidedProposal.getPayload().setStatus(AmlWhitelistEntryChangedPayloadV1.Status.PROPOSED);
        AmlWhitelistEntryChangedV1 revokedByNobody = approvedWhitelistEntry();
        revokedByNobody.getPayload().setStatus(AmlWhitelistEntryChangedPayloadV1.Status.REVOKED);

        assertThat(List.of(approvedByNobody, decidedProposal, revokedByNobody)).allSatisfy(event ->
                assertThat(validator.validate(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1,
                        jsonMapper.writeValueAsString(event))).isNotEmpty());
    }

    @Test
    void itgcControlRunCompleted_everyOutcome_conformsToSchema() {
        ItgcControlRunCompletedV1 withFindings = controlRun();
        withFindings.getPayload().withOutcome(ItgcControlRunCompletedPayloadV1.Outcome.NOT_EFFECTIVE)
                .withFindingCount(2).withAcceptedFindingCount(1).withFindingCountBeforePeriod(3)
                .withAuditPeriodVersion(1).withAuditPeriodStart(Instant.parse("2026-12-08T21:00:00Z"));
        ItgcControlRunCompletedV1 withoutSource = controlRun();
        withoutSource.getPayload().withOutcome(ItgcControlRunCompletedPayloadV1.Outcome.SOURCE_UNAVAILABLE)
                .withUnavailableReason(ItgcControlRunCompletedPayloadV1.UnavailableReason.NO_ANSWER)
                .withPopulationSize(0).withSampleSize(0);

        assertThat(List.of(controlRun(), withFindings, withoutSource)).allSatisfy(event ->
                assertThat(validateControlRun(event)).isEmpty());
        // Events from before risks could be accepted, or there were audit periods, do not have the fields.
        assertThat(controlRun().getPayload().getAcceptedFindingCount()).isZero();
        assertThat(controlRun().getPayload().getAuditPeriodVersion()).isNull();
        assertThat(controlRun().getPayload().getFindingCountBeforePeriod()).isZero();
    }

    /** Some tests ran and one had no answer: with findings that is a verdict, without any it is none. */
    @Test
    void itgcControlRunCompleted_aTestWithoutAnAnswer_isNeverEffective() {
        List<UnavailableTestV1> unavailable = List.of(
                new UnavailableTestV1().withTest("UNUSED_ACCOUNT").withReason("OBSERVED_TOO_SHORT"));
        ItgcControlRunCompletedV1 withFindings = controlRun();
        withFindings.getPayload().withOutcome(ItgcControlRunCompletedPayloadV1.Outcome.NOT_EFFECTIVE)
                .withFindingCount(2).withUnavailableTests(unavailable);
        ItgcControlRunCompletedV1 withoutFindings = controlRun();
        withoutFindings.getPayload().withOutcome(ItgcControlRunCompletedPayloadV1.Outcome.SOURCE_UNAVAILABLE)
                .withUnavailableReason(ItgcControlRunCompletedPayloadV1.UnavailableReason.OBSERVED_TOO_SHORT)
                .withUnavailableTests(unavailable);
        ItgcControlRunCompletedV1 effective = controlRun();
        effective.getPayload().withUnavailableTests(unavailable);

        assertThat(List.of(withFindings, withoutFindings))
                .allSatisfy(event -> assertThat(validateControlRun(event)).isEmpty());
        assertThat(validateControlRun(effective)).isNotEmpty();
    }

    /** A verdict that its own numbers contradict, or a missing source without its reason, is no event. */
    @Test
    void itgcControlRunCompleted_factsThatDoNotFitTheOutcome_areRejected() {
        ItgcControlRunCompletedV1 effectiveWithFindings = controlRun();
        effectiveWithFindings.getPayload().setFindingCount(1);
        ItgcControlRunCompletedV1 notEffectiveWithoutFindings = controlRun();
        notEffectiveWithoutFindings.getPayload().setOutcome(ItgcControlRunCompletedPayloadV1.Outcome.NOT_EFFECTIVE);
        ItgcControlRunCompletedV1 unavailableWithoutReason = controlRun();
        unavailableWithoutReason.getPayload()
                .withOutcome(ItgcControlRunCompletedPayloadV1.Outcome.SOURCE_UNAVAILABLE)
                .withPopulationSize(0).withSampleSize(0);

        assertThat(List.of(effectiveWithFindings, notEffectiveWithoutFindings, unavailableWithoutReason))
                .allSatisfy(event -> assertThat(validateControlRun(event)).isNotEmpty());
    }

    /** An opening decides nothing; a decision names the account and the verdict. */
    @Test
    void accessReviewChanged_onlyWhatFitsTheStep_conformsToSchema() {
        AccessReviewChangedV1 decided = accessReviewOpened();
        decided.getPayload().withStep(AccessReviewChangedPayloadV1.Step.DECIDED).withDecidedCount(1)
                .withAccountId(UUID.randomUUID().toString()).withVerdict(AccessReviewChangedPayloadV1.Verdict.REMOVE);
        AccessReviewChangedV1 decidedWithoutVerdict = accessReviewOpened();
        decidedWithoutVerdict.getPayload().withStep(AccessReviewChangedPayloadV1.Step.DECIDED).withDecidedCount(1)
                .withAccountId(UUID.randomUUID().toString());
        AccessReviewChangedV1 openedWithVerdict = accessReviewOpened();
        openedWithVerdict.getPayload().setVerdict(AccessReviewChangedPayloadV1.Verdict.KEEP);

        assertThat(List.of(accessReviewOpened(), decided))
                .allSatisfy(event -> assertThat(validateAccessReview(event)).isEmpty());
        assertThat(List.of(decidedWithoutVerdict, openedWithVerdict))
                .allSatisfy(event -> assertThat(validateAccessReview(event)).isNotEmpty());
    }

    private List<String> validateAccessReview(AccessReviewChangedV1 event) {
        return List.copyOf(validator.validate(EventCatalog.ACCESS_REVIEW_CHANGED_V1,
                jsonMapper.writeValueAsString(event)));
    }

    private static AccessReviewChangedV1 accessReviewOpened() {
        UUID reviewId = UUID.randomUUID();
        return new AccessReviewChangedV1()
                .withEventId(UUID.randomUUID())
                .withEventType("AccessReviewChanged")
                .withSchemaVersion(1)
                .withOccurredAt(Instant.parse("2026-12-25T06:00:00Z"))
                .withCorrelationId(reviewId.toString())
                .withActorUserId("a1000000-0000-4000-8000-000000000012")
                .withPayload(new AccessReviewChangedPayloadV1().withReviewId(reviewId)
                        .withStep(AccessReviewChangedPayloadV1.Step.OPENED)
                        .withStatus(AccessReviewChangedPayloadV1.Status.OPEN).withAccountCount(11).withDecidedCount(0));
    }

    /** A pack without a usable digest cannot be checked later, so its event is refused. */
    @Test
    void itgcEvidenceEvents_conformToTheirSchemas_andAPackNeedsItsDigest() {
        UUID packId = UUID.randomUUID();
        Instant madeAt = Instant.parse("2026-12-26T06:00:00Z");
        ItgcEvidencePackGeneratedV1 generated = packGenerated(packId, madeAt);
        ItgcEvidenceKeyRevealedV1 revealed = new ItgcEvidenceKeyRevealedV1().withEventId(UUID.randomUUID())
                .withEventType("ItgcEvidenceKeyRevealed").withSchemaVersion(1).withOccurredAt(madeAt)
                .withCorrelationId(packId.toString()).withActorUserId("a1000000-0000-4000-8000-000000000007")
                .withPayload(new ItgcEvidenceKeyRevealedPayloadV1().withPackId(packId).withRevealedAt(madeAt)
                        .withReasonCode(ItgcEvidenceKeyRevealedPayloadV1.ReasonCode.AUDIT_SAMPLING));
        ItgcEvidenceKeyDestroyedV1 destroyed = new ItgcEvidenceKeyDestroyedV1().withEventId(UUID.randomUUID())
                .withEventType("ItgcEvidenceKeyDestroyed").withSchemaVersion(1).withOccurredAt(madeAt)
                .withCorrelationId(packId.toString()).withActorUserId("system:itgc-pack-retention")
                .withPayload(new ItgcEvidenceKeyDestroyedPayloadV1().withPackId(packId)
                        .withPackGeneratedAt(madeAt).withDestroyedAt(madeAt));

        assertThat(validator.validate(EventCatalog.ITGC_EVIDENCE_PACK_GENERATED_V1,
                jsonMapper.writeValueAsString(generated))).isEmpty();
        assertThat(validator.validate(EventCatalog.ITGC_EVIDENCE_KEY_REVEALED_V1,
                jsonMapper.writeValueAsString(revealed))).isEmpty();
        assertThat(validator.validate(EventCatalog.ITGC_EVIDENCE_KEY_DESTROYED_V1,
                jsonMapper.writeValueAsString(destroyed))).isEmpty();

        generated.getPayload().setManifestSha256("not a digest");
        assertThat(validator.validate(EventCatalog.ITGC_EVIDENCE_PACK_GENERATED_V1,
                jsonMapper.writeValueAsString(generated))).isNotEmpty();
    }

    private static ItgcEvidencePackGeneratedV1 packGenerated(UUID packId, Instant madeAt) {
        return new ItgcEvidencePackGeneratedV1().withEventId(UUID.randomUUID())
                .withEventType("ItgcEvidencePackGenerated").withSchemaVersion(1).withOccurredAt(madeAt)
                .withCorrelationId(packId.toString()).withActorUserId("a1000000-0000-4000-8000-000000000012")
                .withPayload(new ItgcEvidencePackGeneratedPayloadV1().withPackId(packId).withAuditPeriodVersion(1)
                        .withCoversFrom(Instant.parse("2026-12-08T21:00:00Z")).withManifestSha256("0a".repeat(32))
                        .withGeneratedAt(madeAt));
    }

    @Test
    void amlCaseworkEvents_generatedDtos_conformToTheirSchemas() {
        assertThat(validator.validate(EventCatalog.AML_ALERT_TRIAGED_V1,
                jsonMapper.writeValueAsString(reviewedDismissal()))).isEmpty();
        assertThat(validator.validate(EventCatalog.AML_CASE_CHANGED_V1,
                jsonMapper.writeValueAsString(closedCase()))).isEmpty();
    }

    /** An opening names exactly what was opened, so the trail can be searched by it. */
    @Test
    void amlPersonalDataRevealed_namesWhatWasOpened_andNothingElse() {
        assertThat(validator.validate(EventCatalog.AML_PERSONAL_DATA_REVEALED_V1,
                jsonMapper.writeValueAsString(partiesRevealed()))).isEmpty();
        AmlPersonalDataRevealedV1 withoutTransfer = partiesRevealed();
        withoutTransfer.getPayload().setTransferId(null);
        AmlPersonalDataRevealedV1 notesOfATransfer = partiesRevealed();
        notesOfATransfer.getPayload().setSubject(AmlPersonalDataRevealedPayloadV1.Subject.CASE_NOTES);
        AmlPersonalDataRevealedV1 noteOfACase = partiesRevealed();
        noteOfACase.getPayload().setSubject(AmlPersonalDataRevealedPayloadV1.Subject.DISMISSAL_NOTE);

        assertThat(List.of(withoutTransfer, notesOfATransfer, noteOfACase)).allSatisfy(event ->
                assertThat(validator.validate(EventCatalog.AML_PERSONAL_DATA_REVEALED_V1,
                        jsonMapper.writeValueAsString(event))).isNotEmpty());
    }

    /** The digest is what a pack is checked against later, so an event without a usable one is no event. */
    @Test
    void amlEvidencePackGenerated_carriesTheDigest() {
        assertThat(validator.validate(EventCatalog.AML_EVIDENCE_PACK_GENERATED_V1,
                jsonMapper.writeValueAsString(evidencePackGenerated("0f".repeat(32))))).isEmpty();
        assertThat(validator.validate(EventCatalog.AML_EVIDENCE_PACK_GENERATED_V1,
                jsonMapper.writeValueAsString(evidencePackGenerated("0F")))).isNotEmpty();
    }

    @Test
    void amlEvidenceKeyEvents_withAndWithoutThePart_conformToTheirSchemas() {
        assertThat(validator.validate(EventCatalog.AML_EVIDENCE_KEY_REVEALED_V1,
                jsonMapper.writeValueAsString(evidenceKeyRevealed()))).isEmpty();
        assertThat(validator.validate(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1,
                jsonMapper.writeValueAsString(evidenceKeyDestroyed()))).isEmpty();
        String ofBothParts = jsonMapper.writeValueAsString(evidenceKeyDestroyed())
                .replace("\"part\":\"PARTIES\",", "");
        assertThat(ofBothParts).doesNotContain("PARTIES");
        assertThat(validator.validate(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1, ofBothParts))
                .as("as published before the parts were split").isEmpty();
    }

    @Test
    void amlCaseRecordDeleted_generatedDtos_conformToTheSchema() {
        assertThat(List.of(caseDeleted(), dismissedAlertDeleted())).allSatisfy(event ->
                assertThat(validator.validate(EventCatalog.AML_CASE_RECORD_DELETED_V1,
                        jsonMapper.writeValueAsString(event))).isEmpty());
    }

    /** ITGC-DAT-01 looks the decision up in the audit trail, so the event says which one it was. */
    @Test
    void amlCaseRecordDeleted_withoutTheRecordOrItsDecision_isRejected() {
        AmlCaseRecordDeletedV1 noCase = caseDeleted();
        noCase.getPayload().setCaseId(null);
        AmlCaseRecordDeletedV1 noAlert = dismissedAlertDeleted();
        noAlert.getPayload().setAlertId(null);
        AmlCaseRecordDeletedV1 bothRecords = caseDeleted();
        bothRecords.getPayload().setAlertId(UUID.randomUUID());
        AmlCaseRecordDeletedV1 undecided = caseDeleted();
        undecided.getPayload().setDecidedAt(null);

        assertThat(List.of(noCase, noAlert, bothRecords, undecided)).allSatisfy(event ->
                assertThat(validator.validate(EventCatalog.AML_CASE_RECORD_DELETED_V1,
                        jsonMapper.writeValueAsString(event))).isNotEmpty());
    }

    /** The trail says who tried a name and where, never the name (ADR-0034). */
    @Test
    void amlPartyNameRefused_saysWhoAndWhere_ofOneRecord() {
        AmlPartyNameRefusedV1 onAlert = nameRefused(new AmlPartyNameRefusedPayloadV1().withAlertId(UUID.randomUUID()));
        AmlPartyNameRefusedV1 onCase = nameRefused(new AmlPartyNameRefusedPayloadV1().withCaseId(UUID.randomUUID()));
        AmlPartyNameRefusedV1 nowhere = nameRefused(new AmlPartyNameRefusedPayloadV1());
        AmlPartyNameRefusedV1 onBoth = nameRefused(new AmlPartyNameRefusedPayloadV1().withAlertId(UUID.randomUUID())
                .withCaseId(UUID.randomUUID()));

        assertThat(List.of(onAlert, onCase)).allSatisfy(event -> assertThat(validator.validate(
                EventCatalog.AML_PARTY_NAME_REFUSED_V1, jsonMapper.writeValueAsString(event))).isEmpty());
        assertThat(List.of(nowhere, onBoth)).allSatisfy(event -> assertThat(validator.validate(
                EventCatalog.AML_PARTY_NAME_REFUSED_V1, jsonMapper.writeValueAsString(event))).isNotEmpty());
        String withName = jsonMapper.writeValueAsString(onAlert)
                .replace("\"refusedAt\"", "\"name\":\"Ayşe Örnek\",\"refusedAt\"");
        assertThat(validator.validate(EventCatalog.AML_PARTY_NAME_REFUSED_V1, withName)).isNotEmpty();
    }

    /** ITGC-DAT-01 judges from the outcome and the closure whether a key went too early or too late. */
    @Test
    void amlEvidenceKeyDestroyed_withoutWhatDecidesWhenItWasDue_isRejected() {
        AmlEvidenceKeyDestroyedV1 withoutOutcome = evidenceKeyDestroyed();
        withoutOutcome.getPayload().setOutcome(null);
        AmlEvidenceKeyDestroyedV1 withoutClosure = evidenceKeyDestroyed();
        withoutClosure.getPayload().setClosedAt(null);

        assertThat(List.of(withoutOutcome, withoutClosure)).allSatisfy(event ->
                assertThat(validator.validate(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1,
                        jsonMapper.writeValueAsString(event))).isNotEmpty());
    }

    /** ITGC-APP-02 reads who closed a case and who proposed it: a closure without either is no event. */
    @Test
    void amlCaseworkEvents_factsThatDoNotFitTheDecision_areRejected() {
        AmlCaseChangedV1 closedByNobody = closedCase();
        closedByNobody.getPayload().setClosedBy(null);
        AmlCaseChangedV1 proposedByNobody = closedCase();
        proposedByNobody.getPayload().setProposedBy(null);
        AmlCaseChangedV1 closedWithoutReason = closedCase();
        closedWithoutReason.getPayload().setReasonCode(null);
        AmlCaseChangedV1 openWithOutcome = closedCase();
        openWithOutcome.getPayload().setStatus(AmlCaseChangedPayloadV1.Status.OPEN);
        AmlAlertTriagedV1 reviewedByNobody = reviewedDismissal();
        reviewedByNobody.getPayload().setReviewedBy(null);

        assertThat(List.of(closedByNobody, proposedByNobody, closedWithoutReason, openWithOutcome))
                .allSatisfy(event -> assertThat(validator.validate(EventCatalog.AML_CASE_CHANGED_V1,
                        jsonMapper.writeValueAsString(event))).isNotEmpty());
        assertThat(validator.validate(EventCatalog.AML_ALERT_TRIAGED_V1,
                jsonMapper.writeValueAsString(reviewedByNobody))).isNotEmpty();
    }

    /** The analyst's note stays in aml-monitor's database: no event has a place for it (ADR-0031). */
    @Test
    void amlWhitelistEvents_withTheNote_areRejected() {
        ObjectNode changed = (ObjectNode) jsonMapper.valueToTree(approvedWhitelistEntry());
        ((ObjectNode) changed.get("payload")).put("note", "Born in another year than the listed person");
        ObjectNode revealed = (ObjectNode) jsonMapper.valueToTree(whitelistNoteRevealed());
        ((ObjectNode) revealed.get("payload")).put("note", "Born in another year than the listed person");

        assertThat(validator.validate(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1, changed.toString())).isNotEmpty();
        assertThat(validator.validate(EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1, revealed.toString())).isNotEmpty();
    }

    @Test
    void paymentClosed_generatedDto_conformsToSchema() {
        assertThat(validator.validate(EventCatalog.PAYMENT_CLOSED_V1,
                jsonMapper.writeValueAsString(paymentClosed(PaymentClosedPayloadV1.Reason.EXPIRED, null)))).isEmpty();
        assertThat(validator.validate(EventCatalog.PAYMENT_CLOSED_V1, jsonMapper.writeValueAsString(
                paymentClosed(PaymentClosedPayloadV1.Reason.FAILED, "DAILY_LIMIT_EXCEEDED")))).isEmpty();
    }

    /** A failure names transfer-service's code; a rejection or expiry has none. */
    @Test
    void paymentClosed_failureReason_goesWithAFailureOnly() {
        assertThat(validator.validate(EventCatalog.PAYMENT_CLOSED_V1, jsonMapper.writeValueAsString(
                paymentClosed(PaymentClosedPayloadV1.Reason.FAILED, null)))).isNotEmpty();
        assertThat(validator.validate(EventCatalog.PAYMENT_CLOSED_V1, jsonMapper.writeValueAsString(
                paymentClosed(PaymentClosedPayloadV1.Reason.REJECTED, "DAILY_LIMIT_EXCEEDED")))).isNotEmpty();
    }

    /** Only an authorised payment reaches transfer-service, so only it can fail there. */
    @Test
    void paymentClosed_failedBeforeAuthorisation_isRejected() {
        PaymentClosedV1 event = paymentClosed(PaymentClosedPayloadV1.Reason.FAILED, "DAILY_LIMIT_EXCEEDED");
        event.getPayload().setPreviousStatus(PaymentClosedPayloadV1.PreviousStatus.RECEIVED);

        assertThat(validator.validate(EventCatalog.PAYMENT_CLOSED_V1, jsonMapper.writeValueAsString(event)))
                .isNotEmpty();
    }

    @Test
    void paymentClosed_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(
                paymentClosed(PaymentClosedPayloadV1.Reason.REJECTED, null));
        ((ObjectNode) tree.get("payload")).put("creditorName", "Synthetic Payee");

        assertThat(validator.validate(EventCatalog.PAYMENT_CLOSED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void consentGranted_withUnknownScope_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(consentGranted());
        ((ObjectNode) tree.get("payload")).putArray("scopes").add("FULL_ACCESS");

        assertThat(validator.validate(EventCatalog.CONSENT_GRANTED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void event_withoutEnvelopeField_isRejected() {
        String json = jsonMapper.writeValueAsString(accountOpened().withCorrelationId(null));

        assertThat(validator.validate(EventCatalog.ACCOUNT_OPENED_V1, json)).isNotEmpty();
    }

    @Test
    void event_withAnotherEventType_isRejected() {
        String json = jsonMapper.writeValueAsString(accountOpened().withEventType("TransferPosted"));

        assertThat(validator.validate(EventCatalog.ACCOUNT_OPENED_V1, json)).isNotEmpty();
    }

    @Test
    void event_withSchemaVersionNotMatchingTopic_isRejected() {
        String json = jsonMapper.writeValueAsString(accountOpened().withSchemaVersion(2));

        assertThat(validator.validate(EventCatalog.ACCOUNT_OPENED_V1, json)).isNotEmpty();
    }

    @Test
    void amount_withMoreThanTwoFractionDigits_isRejected() {
        TransferPostedPayloadV1 payload = postedPayload();
        payload.setAmount(new MonetaryAmountV1().withAmount("10.005").withCurrency("TRY"));

        String json = jsonMapper.writeValueAsString(transferPosted().withPayload(payload));

        assertThat(validator.validate(EventCatalog.TRANSFER_POSTED_V1, json)).isNotEmpty();
    }

    /** Optional since 2026-12-25 (ADR-0001): an event from before and one that says it are both v1. */
    @Test
    void transferPosted_mayLeaveTheApprovalDecisionOpen() {
        ObjectNode older = (ObjectNode) jsonMapper.valueToTree(transferPosted());
        ObjectNode payload = (ObjectNode) older.get("payload");
        payload.remove(List.of("approvalRequired", "approvalPolicyVersion"));
        assertThat(validator.validate(EventCatalog.TRANSFER_POSTED_V1, older.toString())).isEmpty();

        payload.put("approvalRequired", true).put("approvalPolicyVersion", 1);
        assertThat(validator.validate(EventCatalog.TRANSFER_POSTED_V1, older.toString())).isEmpty();
        payload.put("approvalRequired", "yes");
        assertThat(validator.validate(EventCatalog.TRANSFER_POSTED_V1, older.toString())).isNotEmpty();
    }

    @Test
    void payload_withUnknownField_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(transferPosted());
        ((ObjectNode) tree.get("payload")).put("unexpectedField", "value");

        assertThat(validator.validate(EventCatalog.TRANSFER_POSTED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void envelope_withUnknownField_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(accountOpened());
        tree.put("unexpectedField", "value");

        assertThat(validator.validate(EventCatalog.ACCOUNT_OPENED_V1, tree.toString())).isNotEmpty();
    }

    private static AccountOpenedV1 accountOpened() {
        return new AccountOpenedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.ACCOUNT_OPENED_V1.eventType())
                .withSchemaVersion(EventCatalog.ACCOUNT_OPENED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("user-1")
                .withPayload(new AccountOpenedPayloadV1()
                        .withAccountId(UUID.randomUUID())
                        .withIban(SOURCE_IBAN)
                        .withCustomerId(UUID.randomUUID())
                        .withHolderName("Ayşe Yılmaz")
                        .withCurrency("TRY")
                        .withOpenedAt(NOW));
    }

    private static ConsentGrantedV1 consentGranted() {
        return new ConsentGrantedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.CONSENT_GRANTED_V1.eventType())
                .withSchemaVersion(EventCatalog.CONSENT_GRANTED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("user-1")
                .withPayload(new ConsentGrantedPayloadV1()
                        .withConsentId(UUID.randomUUID())
                        .withCustomerId(UUID.randomUUID())
                        .withTppClientId("synthetic-tpp")
                        .withScopes(List.of(Scope.ACCOUNT_INFORMATION))
                        .withAccountIds(List.of(UUID.randomUUID()))
                        .withValidUntil(NOW.plusSeconds(3600))
                        .withGrantedAt(NOW));
    }

    @Test
    void accessRefused_ofARequest_conformsToSchema() {
        assertThat(validate(accessRefused(AccessRefusedPayloadV1.Kind.REQUEST, "GET", 1))).isEmpty();
        assertThat(validate(accessRefused(AccessRefusedPayloadV1.Kind.REQUEST, "GET", 2))).isNotEmpty();
        assertThat(validate(accessRefused(AccessRefusedPayloadV1.Kind.REQUEST, null, 1))).isNotEmpty();
    }

    @Test
    void accessRefused_inASummary_countsRequestsAndNamesNoMethod() {
        assertThat(validate(accessRefused(AccessRefusedPayloadV1.Kind.SUMMARY, null, 40))).isEmpty();
        assertThat(validate(accessRefused(AccessRefusedPayloadV1.Kind.SUMMARY, null, 0))).isNotEmpty();
        assertThat(validate(accessRefused(AccessRefusedPayloadV1.Kind.SUMMARY, "GET", 40))).isNotEmpty();
    }

    @Test
    void accessRefused_isAbout401And403Only() {
        AccessRefusedV1 event = accessRefused(AccessRefusedPayloadV1.Kind.REQUEST, "GET", 1);
        event.getPayload().setStatus(404);

        assertThat(validate(event)).isNotEmpty();
    }

    /** The path as it was sent holds an account's id, or whatever a caller typed. */
    @Test
    void accessRefused_withAPathInsteadOfItsTemplate_isRejected() {
        AccessRefusedV1 event = accessRefused(AccessRefusedPayloadV1.Kind.REQUEST, "GET", 1);

        event.getPayload().setPathTemplate("/api/v1/accounts/Ay\u015fe Sentetik");
        assertThat(validate(event)).isNotEmpty();
        event.getPayload().setPathTemplate("UNROUTED");
        assertThat(validate(event)).isEmpty();
    }

    @Test
    void accountViewed_givesTheReasonOfWhatWasShown_andNoneOfWhatWasRefused() {
        assertThat(validate(accountViewed(AccountViewedPayloadV1.Outcome.SHOWN, "COMPLAINT"))).isEmpty();
        assertThat(validate(accountViewed(AccountViewedPayloadV1.Outcome.SHOWN, null))).isNotEmpty();
        assertThat(validate(accountViewed(AccountViewedPayloadV1.Outcome.REFUSED, null))).isEmpty();
        assertThat(validate(accountViewed(AccountViewedPayloadV1.Outcome.REFUSED, "COMPLAINT"))).isNotEmpty();
        assertThat(validate(accountViewed(AccountViewedPayloadV1.Outcome.SHOWN, "Ay\u015fe asked"))).isNotEmpty();
    }

    @Test
    void accountViewed_namesOneAccount_andOnlyAListAnyNumber() {
        AccountViewedV1 event = accountViewed(AccountViewedPayloadV1.Outcome.SHOWN, "COMPLAINT");
        event.getPayload().setAccountIds(List.of());

        assertThat(validate(event)).isNotEmpty();
        event.getPayload().setResource(AccountViewedPayloadV1.Resource.ACCOUNT_LIST);
        assertThat(validate(event)).isEmpty();
    }

    @Test
    void accountViewed_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(
                accountViewed(AccountViewedPayloadV1.Outcome.SHOWN, "COMPLAINT"));
        ((ObjectNode) tree.get("payload")).put("iban", TARGET_IBAN);

        assertThat(validator.validate(EventCatalog.ACCOUNT_VIEWED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void transferViewed_givesTheReasonOfWhatWasShown_andNoneOfWhatWasRefused() {
        assertThat(validate(transferViewed(TransferViewedPayloadV1.Outcome.SHOWN, "COMPLAINT"))).isEmpty();
        assertThat(validate(transferViewed(TransferViewedPayloadV1.Outcome.SHOWN, null))).isNotEmpty();
        assertThat(validate(transferViewed(TransferViewedPayloadV1.Outcome.REFUSED, null))).isEmpty();
        assertThat(validate(transferViewed(TransferViewedPayloadV1.Outcome.REFUSED, "COMPLAINT"))).isNotEmpty();
    }

    @Test
    void transferViewed_namesWhatItsResourceIsAbout() {
        TransferViewedV1 event = transferViewed(TransferViewedPayloadV1.Outcome.SHOWN, "COMPLAINT");
        TransferViewedPayloadV1 payload = event.getPayload();

        payload.setReversalIds(List.of(UUID.randomUUID()));
        assertThat(validate(event)).isNotEmpty();
        payload.setResource(TransferViewedPayloadV1.Resource.REVERSAL);
        assertThat(validate(event)).isEmpty();
        payload.setTransferIds(List.of());
        assertThat(validate(event)).isNotEmpty();
        payload.setResource(TransferViewedPayloadV1.Resource.REVERSAL_LIST);
        payload.setReversalIds(List.of());
        assertThat(validate(event)).isEmpty();
    }

    @Test
    void transferViewed_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(
                transferViewed(TransferViewedPayloadV1.Outcome.SHOWN, "COMPLAINT"));
        ((ObjectNode) tree.get("payload")).put("beneficiaryName", "Mehmet Demir");

        assertThat(validator.validate(EventCatalog.TRANSFER_VIEWED_V1, tree.toString())).isNotEmpty();
    }

    @Test
    void amlViewed_namesWhatItsResourceIsAbout() {
        AmlViewedV1 event = amlViewed(AmlViewedPayloadV1.ReasonCode.INVESTIGATION);
        AmlViewedPayloadV1 payload = event.getPayload();
        assertThat(validate(event)).isEmpty();

        payload.setCaseIds(List.of());
        assertThat(validate(event)).as("a case is named").isNotEmpty();
        payload.setResource(AmlViewedPayloadV1.Resource.CASE_LIST);
        assertThat(validate(event)).as("a page may be empty").isEmpty();
        payload.setReasonCode(null);
        assertThat(validate(event)).as("nobody looks without a reason").isNotEmpty();
    }

    /** An assignment explains a look at that case, never one at a queue, a score or an evidence pack (ADR-0038). */
    @Test
    void amlViewed_forAnAssignedCase_isAboutThatCase() {
        AmlViewedV1 event = amlViewed(AmlViewedPayloadV1.ReasonCode.ASSIGNED_CASE);
        assertThat(validate(event)).isEmpty();

        for (AmlViewedPayloadV1.Resource resource : List.of(AmlViewedPayloadV1.Resource.CASE_LIST,
                AmlViewedPayloadV1.Resource.ALERT_LIST, AmlViewedPayloadV1.Resource.EVIDENCE_PACK)) {
            event.getPayload().setResource(resource);
            assertThat(validate(event)).as("%s", resource).isNotEmpty();
        }
    }

    @Test
    void amlViewed_withPersonalData_isRejected() {
        ObjectNode tree = (ObjectNode) jsonMapper.valueToTree(amlViewed(AmlViewedPayloadV1.ReasonCode.CASEWORK));
        ((ObjectNode) tree.get("payload")).put("beneficiaryName", "Mehmet Demir");

        assertThat(validator.validate(EventCatalog.AML_VIEWED_V1, tree.toString())).isNotEmpty();
    }

    private Collection<?> validate(AmlViewedV1 event) {
        return validator.validate(EventCatalog.AML_VIEWED_V1, jsonMapper.writeValueAsString(event));
    }

    private static AmlViewedV1 amlViewed(AmlViewedPayloadV1.ReasonCode reasonCode) {
        return new AmlViewedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_VIEWED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_VIEWED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("staff-1")
                .withPayload(new AmlViewedPayloadV1()
                        .withResource(AmlViewedPayloadV1.Resource.CASE)
                        .withReasonCode(reasonCode)
                        .withAlertIds(List.of(UUID.randomUUID()))
                        .withCaseIds(List.of(UUID.randomUUID()))
                        .withAccountIds(List.of(UUID.randomUUID()))
                        .withCustomerIds(List.of())
                        .withWhitelistEntryIds(List.of()));
    }

    private Collection<?> validate(TransferViewedV1 event) {
        return validator.validate(EventCatalog.TRANSFER_VIEWED_V1, jsonMapper.writeValueAsString(event));
    }

    private static TransferViewedV1 transferViewed(TransferViewedPayloadV1.Outcome outcome, String reasonCode) {
        return new TransferViewedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_VIEWED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_VIEWED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("staff-1")
                .withPayload(new TransferViewedPayloadV1()
                        .withResource(TransferViewedPayloadV1.Resource.TRANSFER)
                        .withOutcome(outcome)
                        .withReasonCode(reasonCode)
                        .withTransferIds(List.of(UUID.randomUUID()))
                        .withReversalIds(List.of()));
    }

    private Collection<?> validate(AccountViewedV1 event) {
        return validator.validate(EventCatalog.ACCOUNT_VIEWED_V1, jsonMapper.writeValueAsString(event));
    }

    private static AccountViewedV1 accountViewed(AccountViewedPayloadV1.Outcome outcome, String reasonCode) {
        return new AccountViewedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.ACCOUNT_VIEWED_V1.eventType())
                .withSchemaVersion(EventCatalog.ACCOUNT_VIEWED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("staff-1")
                .withPayload(new AccountViewedPayloadV1()
                        .withResource(AccountViewedPayloadV1.Resource.BALANCE)
                        .withOutcome(outcome)
                        .withReasonCode(reasonCode)
                        .withAccountIds(List.of(UUID.randomUUID())));
    }

    private Collection<?> validate(AccessRefusedV1 event) {
        return validator.validate(EventCatalog.ACCESS_REFUSED_V1, jsonMapper.writeValueAsString(event));
    }

    private static AccessRefusedV1 accessRefused(AccessRefusedPayloadV1.Kind kind, String method, int count) {
        return new AccessRefusedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.ACCESS_REFUSED_V1.eventType())
                .withSchemaVersion(EventCatalog.ACCESS_REFUSED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("customer-1")
                .withPayload(new AccessRefusedPayloadV1()
                        .withKind(kind)
                        .withPathTemplate("/api/v1/accounts/**")
                        .withMethod(method)
                        .withStatus(403)
                        .withCount(count)
                        .withFirstRefusedAt(NOW)
                        .withLastRefusedAt(NOW));
    }

    private Collection<?> validate(AccountInformationReadV1 event) {
        return validator.validate(EventCatalog.ACCOUNT_INFORMATION_READ_V1, jsonMapper.writeValueAsString(event));
    }

    private static AccountInformationReadV1 accountInformationRead(UUID customerId, String outcome) {
        return new AccountInformationReadV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.ACCOUNT_INFORMATION_READ_V1.eventType())
                .withSchemaVersion(EventCatalog.ACCOUNT_INFORMATION_READ_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("synthetic-tpp")
                .withPayload(new AccountInformationReadPayloadV1()
                        .withConsentId(UUID.randomUUID())
                        .withTppClientId("synthetic-tpp")
                        .withCustomerId(customerId)
                        .withResource(AccountInformationReadPayloadV1.Resource.BALANCE)
                        .withAccountIds(List.of(UUID.randomUUID()))
                        .withOutcome(outcome)
                        .withReadAt(NOW));
    }

    private static ConsentClosedV1 consentClosed() {
        return new ConsentClosedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.CONSENT_CLOSED_V1.eventType())
                .withSchemaVersion(EventCatalog.CONSENT_CLOSED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("system:consent-expiry")
                .withPayload(new ConsentClosedPayloadV1()
                        .withConsentId(UUID.randomUUID())
                        .withCustomerId(UUID.randomUUID())
                        .withTppClientId("synthetic-tpp")
                        .withReason(ConsentClosedPayloadV1.Reason.EXPIRED)
                        .withPreviousStatus(ConsentClosedPayloadV1.PreviousStatus.AUTHORISED)
                        .withClosedAt(NOW));
    }

    private static PaymentInitiatedV1 paymentInitiated() {
        return new PaymentInitiatedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.PAYMENT_INITIATED_V1.eventType())
                .withSchemaVersion(EventCatalog.PAYMENT_INITIATED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("user-1")
                .withPayload(new PaymentInitiatedPayloadV1()
                        .withPaymentId(UUID.randomUUID())
                        .withConsentId(UUID.randomUUID())
                        .withTppClientId("synthetic-tpp")
                        .withCustomerId(UUID.randomUUID())
                        .withDebtorAccountId(UUID.randomUUID())
                        .withTransferId(UUID.randomUUID())
                        .withInitiatedAt(NOW));
    }

    private static AmlAlertRaisedV1 amlAlertRaised() {
        UUID transferId = UUID.randomUUID();
        return new AmlAlertRaisedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_ALERT_RAISED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_ALERT_RAISED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("system:aml-detection")
                .withPayload(new AmlAlertRaisedPayloadV1()
                        .withAlertId(UUID.randomUUID())
                        .withRuleId("R01")
                        .withRuleVersion(1)
                        .withParameterDigest("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
                        .withAccountId(UUID.randomUUID())
                        .withTriggeringEventIds(List.of(UUID.randomUUID(), UUID.randomUUID()))
                        .withTransferIds(List.of(transferId))
                        .withWindowFrom(NOW.minusSeconds(3600))
                        .withWindowUntil(NOW)
                        .withTransferCount(3)
                        .withTotalAmount(new MonetaryAmountV1().withAmount("141000.00").withCurrency("TRY"))
                        .withThresholdAmount(new MonetaryAmountV1().withAmount("50000.00").withCurrency("TRY"))
                        .withScore("1.00"));
    }

    private static AmlWhitelistEntryChangedV1 approvedWhitelistEntry() {
        UUID accountId = UUID.randomUUID();
        return new AmlWhitelistEntryChangedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-supervisor-1")
                .withPayload(new AmlWhitelistEntryChangedPayloadV1()
                        .withWhitelistEntryId(UUID.randomUUID())
                        .withGroupingKey(accountId + "/UN_CONSOLIDATED/QDi.901")
                        .withAccountId(accountId)
                        .withListSource("UN_CONSOLIDATED")
                        .withListEntryId("QDi.901")
                        .withListVersionId(UUID.randomUUID())
                        .withListEntryDigest("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
                        .withAlertId(UUID.randomUUID())
                        .withStatus(AmlWhitelistEntryChangedPayloadV1.Status.APPROVED)
                        .withReasonCode(AmlWhitelistEntryChangedPayloadV1.ReasonCode.DIFFERENT_BIRTH_DATE)
                        .withValidityDays(180)
                        .withProposedBy("aml-analyst-1")
                        .withProposedAt(NOW.minusSeconds(60))
                        .withDecidedBy("aml-supervisor-1")
                        .withDecidedAt(NOW)
                        .withEndsAt(NOW.plusSeconds(86_400)));
    }

    private static AmlPersonalDataRevealedV1 partiesRevealed() {
        return new AmlPersonalDataRevealedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_PERSONAL_DATA_REVEALED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_PERSONAL_DATA_REVEALED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-analyst-1")
                .withPayload(new AmlPersonalDataRevealedPayloadV1()
                        .withSubject(AmlPersonalDataRevealedPayloadV1.Subject.TRANSFER_PARTIES)
                        .withAccountId(UUID.randomUUID())
                        .withCaseId(UUID.randomUUID())
                        .withTransferId(UUID.randomUUID())
                        .withReasonCode(AmlPersonalDataRevealedPayloadV1.ReasonCode.INVESTIGATION)
                        .withRevealedAt(NOW));
    }

    private static AmlEvidencePackGeneratedV1 evidencePackGenerated(String digest) {
        return new AmlEvidencePackGeneratedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_EVIDENCE_PACK_GENERATED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_EVIDENCE_PACK_GENERATED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-supervisor-1")
                .withPayload(new AmlEvidencePackGeneratedPayloadV1()
                        .withCaseId(UUID.randomUUID())
                        .withAccountId(UUID.randomUUID())
                        .withCaseVersion(5)
                        .withManifestSha256(digest)
                        .withGeneratedAt(NOW));
    }

    private static AmlEvidenceKeyRevealedV1 evidenceKeyRevealed() {
        return new AmlEvidenceKeyRevealedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_EVIDENCE_KEY_REVEALED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_EVIDENCE_KEY_REVEALED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-supervisor-1")
                .withPayload(new AmlEvidenceKeyRevealedPayloadV1()
                        .withCaseId(UUID.randomUUID())
                        .withAccountId(UUID.randomUUID())
                        .withPart(AmlEvidenceKeyRevealedPayloadV1.Part.NOTES)
                        .withReasonCode(AmlEvidenceKeyRevealedPayloadV1.ReasonCode.DECISION_REVIEW)
                        .withRevealedAt(NOW));
    }

    private static AmlCaseRecordDeletedV1 caseDeleted() {
        return recordDeleted(new AmlCaseRecordDeletedPayloadV1()
                .withRecordType(AmlCaseRecordDeletedPayloadV1.RecordType.CASE)
                .withCaseId(UUID.randomUUID()));
    }

    private static AmlCaseRecordDeletedV1 dismissedAlertDeleted() {
        return recordDeleted(new AmlCaseRecordDeletedPayloadV1()
                .withRecordType(AmlCaseRecordDeletedPayloadV1.RecordType.DISMISSED_ALERT)
                .withAlertId(UUID.randomUUID()));
    }

    private static AmlCaseRecordDeletedV1 recordDeleted(AmlCaseRecordDeletedPayloadV1 payload) {
        return new AmlCaseRecordDeletedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_CASE_RECORD_DELETED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_CASE_RECORD_DELETED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("system:aml-case-retention")
                .withPayload(payload.withAccountId(UUID.randomUUID()).withDecidedAt(NOW).withDeletedAt(NOW));
    }

    private static AmlPartyNameRefusedV1 nameRefused(AmlPartyNameRefusedPayloadV1 payload) {
        return new AmlPartyNameRefusedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_PARTY_NAME_REFUSED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_PARTY_NAME_REFUSED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-analyst-1")
                .withPayload(payload.withRefusedAt(NOW));
    }

    private static AmlEvidenceKeyDestroyedV1 evidenceKeyDestroyed() {
        return new AmlEvidenceKeyDestroyedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_EVIDENCE_KEY_DESTROYED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("system:aml-case-retention")
                .withPayload(new AmlEvidenceKeyDestroyedPayloadV1()
                        .withCaseId(UUID.randomUUID())
                        .withAccountId(UUID.randomUUID())
                        .withPart(AmlEvidenceKeyDestroyedPayloadV1.Part.PARTIES)
                        .withOutcome(AmlEvidenceKeyDestroyedPayloadV1.Outcome.FALSE_POSITIVE)
                        .withClosedAt(NOW.minusSeconds(90L * 86_400))
                        .withDestroyedAt(NOW));
    }

    private static AmlAlertTriagedV1 reviewedDismissal() {
        return new AmlAlertTriagedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_ALERT_TRIAGED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_ALERT_TRIAGED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-supervisor-1")
                .withPayload(new AmlAlertTriagedPayloadV1()
                        .withAlertId(UUID.randomUUID())
                        .withAccountId(UUID.randomUUID())
                        .withDecision(AmlAlertTriagedPayloadV1.Decision.DISMISSAL_UPHELD)
                        .withReasonCode(AmlAlertTriagedPayloadV1.ReasonCode.EXPECTED_ACTIVITY)
                        .withSampledForReview(true)
                        .withDismissedBy("aml-analyst-1")
                        .withDismissedAt(NOW)
                        .withReviewedBy("aml-supervisor-1")
                        .withReviewedAt(NOW));
    }

    private static AmlCaseChangedV1 closedCase() {
        return new AmlCaseChangedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_CASE_CHANGED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_CASE_CHANGED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-supervisor-1")
                .withPayload(new AmlCaseChangedPayloadV1()
                        .withCaseId(UUID.randomUUID())
                        .withAccountId(UUID.randomUUID())
                        .withVersion(4)
                        .withAction(AmlCaseChangedPayloadV1.Action.CLOSED)
                        .withStatus(AmlCaseChangedPayloadV1.Status.CLOSED)
                        .withAlertIds(List.of())
                        .withReasonCode("EXPECTED_ACTIVITY")
                        .withOpenedBy("aml-analyst-1")
                        .withAssignedTo("aml-analyst-1")
                        .withOutcome(AmlCaseChangedPayloadV1.Outcome.FALSE_POSITIVE)
                        .withProposedBy("aml-analyst-1")
                        .withClosedBy("aml-supervisor-1"));
    }

    private static AmlWhitelistNoteRevealedV1 whitelistNoteRevealed() {
        return new AmlWhitelistNoteRevealedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_WHITELIST_NOTE_REVEALED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("aml-supervisor-1")
                .withPayload(new AmlWhitelistNoteRevealedPayloadV1()
                        .withWhitelistEntryId(UUID.randomUUID())
                        .withGroupingKey(UUID.randomUUID() + "/OFAC_SDN/90001")
                        .withReasonCode(AmlWhitelistNoteRevealedPayloadV1.ReasonCode.AUDIT_SAMPLING)
                        .withRevealedAt(NOW));
    }

    private static AmlMatchSuppressedV1 matchSuppressed() {
        UUID accountId = UUID.randomUUID();
        return new AmlMatchSuppressedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.AML_MATCH_SUPPRESSED_V1.eventType())
                .withSchemaVersion(EventCatalog.AML_MATCH_SUPPRESSED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("system:aml-detection")
                .withPayload(new AmlMatchSuppressedPayloadV1()
                        .withAlertId(UUID.randomUUID())
                        .withRuleId("R05")
                        .withRuleVersion(1)
                        .withParameterDigest("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
                        .withAccountId(accountId)
                        .withTriggeringEventIds(List.of(UUID.randomUUID()))
                        .withTransferIds(List.of(UUID.randomUUID()))
                        .withGroupingKey(accountId + "/EU_FSF/EU.9001.1")
                        .withListSource("EU_FSF")
                        .withListVersionId(UUID.randomUUID())
                        .withListEntryId("EU.9001.1")
                        .withSimilarity("0.9312")
                        .withWhitelistEntryId(UUID.randomUUID())
                        .withApprovedBy("aml-supervisor-1"));
    }

    private static PaymentClosedV1 paymentClosed(PaymentClosedPayloadV1.Reason reason, String failureReason) {
        PaymentClosedPayloadV1.PreviousStatus previous = reason == PaymentClosedPayloadV1.Reason.FAILED
                ? PaymentClosedPayloadV1.PreviousStatus.AUTHORISING : PaymentClosedPayloadV1.PreviousStatus.RECEIVED;
        return new PaymentClosedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.PAYMENT_CLOSED_V1.eventType())
                .withSchemaVersion(EventCatalog.PAYMENT_CLOSED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-1")
                .withActorUserId("system:consent-expiry")
                .withPayload(new PaymentClosedPayloadV1()
                        .withPaymentId(UUID.randomUUID())
                        .withConsentId(UUID.randomUUID())
                        .withTppClientId("synthetic-tpp")
                        .withCustomerId(UUID.randomUUID())
                        .withDebtorAccountId(UUID.randomUUID())
                        .withReason(reason)
                        .withFailureReason(failureReason)
                        .withPreviousStatus(previous)
                        .withClosedAt(NOW));
    }

    private static TransferApprovedV1 transferApproved() {
        return new TransferApprovedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_APPROVED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_APPROVED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-2")
                .withActorUserId("checker-1")
                .withPayload(approvedPayload());
    }

    private static TransferApprovedPayloadV1 approvedPayload() {
        TransferApprovedPayloadV1 payload = withTransferDetails(new TransferApprovedPayloadV1().withApprovedAt(NOW),
                "250000.00", TransferDetailsV1.Channel.INTERNET_BANKING);
        payload.setCheckerUserId("checker-1");
        return payload;
    }

    private static TransferPostedV1 transferPosted() {
        return new TransferPostedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_POSTED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_POSTED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-3")
                .withActorUserId("system")
                .withPayload(postedPayload());
    }

    private static TransferPostedPayloadV1 postedPayload() {
        return withTransferDetails(new TransferPostedPayloadV1().withPostingId(UUID.randomUUID()).withPostedAt(NOW),
                "1500.00", TransferDetailsV1.Channel.MOBILE);
    }

    private static TransferRequestedV1 transferRequested(boolean approvalRequired) {
        return new TransferRequestedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_REQUESTED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_REQUESTED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-4")
                .withActorUserId("maker-1")
                .withPayload(withTransferDetails(new TransferRequestedPayloadV1()
                                .withRequestedAt(NOW)
                                .withApprovalRequired(approvalRequired),
                        "75000.00", TransferDetailsV1.Channel.BRANCH));
    }

    private static TransferFailedV1 transferFailed(String failureCode) {
        return new TransferFailedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_FAILED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_FAILED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-5")
                .withActorUserId("system")
                .withPayload(withTransferDetails(new TransferFailedPayloadV1()
                                .withFailureCode(failureCode)
                                .withFailedAt(NOW),
                        "99.99", TransferDetailsV1.Channel.API));
    }

    private static TransferReversalRequestedV1 reversalRequested() {
        return new TransferReversalRequestedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_REVERSAL_REQUESTED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-6")
                .withActorUserId("reverser-1")
                .withPayload(withReversalDetails(new TransferReversalRequestedPayloadV1().withRequestedAt(NOW), null));
    }

    private static TransferReversalApprovedV1 reversalApproved() {
        return new TransferReversalApprovedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_REVERSAL_APPROVED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_REVERSAL_APPROVED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-7")
                .withActorUserId("checker-2")
                .withPayload(withReversalDetails(new TransferReversalApprovedPayloadV1().withApprovedAt(NOW),
                        "checker-2"));
    }

    private static TransferReversalRejectedV1 reversalRejected(String rejectionCode) {
        return new TransferReversalRejectedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_REVERSAL_REJECTED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_REVERSAL_REJECTED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-8")
                .withActorUserId("checker-2")
                .withPayload(withReversalDetails(new TransferReversalRejectedPayloadV1()
                        .withRejectionCode(rejectionCode).withRejectedAt(NOW), "checker-2"));
    }

    private static TransferReversedV1 reversed() {
        UUID reversalId = UUID.randomUUID();
        TransferReversedPayloadV1 payload = withReversalDetails(new TransferReversedPayloadV1()
                .withPostingId(reversalId).withReversedAt(NOW), "checker-2");
        payload.setReversalId(reversalId);
        return new TransferReversedV1()
                .withEventId(UUID.randomUUID())
                .withEventType(EventCatalog.TRANSFER_REVERSED_V1.eventType())
                .withSchemaVersion(EventCatalog.TRANSFER_REVERSED_V1.schemaVersion())
                .withOccurredAt(NOW)
                .withCorrelationId("correlation-9")
                .withActorUserId("checker-2")
                .withPayload(payload);
    }

    /** A reversal of a transfer above the threshold: both maker-checker pairs are filled in. */
    private static <T extends TransferReversalDetailsV1> T withReversalDetails(T payload, String reversalChecker) {
        withTransferDetails(payload, "250000.00", TransferDetailsV1.Channel.INTERNET_BANKING);
        payload.setCheckerUserId("checker-1");
        payload.setReversalId(UUID.randomUUID());
        payload.setReasonCode(ReasonCode.DUPLICATE_TRANSFER);
        payload.setReversalRequesterUserId("reverser-1");
        payload.setReversalCheckerUserId(reversalChecker);
        return payload;
    }

    /** Fills the fields every transfer event shares; checkerUserId stays null (below the approval threshold). */
    private static <T extends TransferDetailsV1> T withTransferDetails(T payload, String amount,
                                                                       TransferDetailsV1.Channel channel) {
        payload.setTransferId(UUID.randomUUID());
        payload.setSourceAccountId(UUID.randomUUID());
        payload.setSourceIban(SOURCE_IBAN);
        payload.setTargetAccountId(UUID.randomUUID());
        payload.setTargetIban(TARGET_IBAN);
        payload.setBeneficiaryName("Mehmet Demir");
        payload.setAmount(new MonetaryAmountV1().withAmount(amount).withCurrency("TRY"));
        payload.setChannel(channel);
        payload.setMakerUserId("maker-1");
        payload.setCheckerUserId(null);
        return payload;
    }

    private List<String> validateControlRun(ItgcControlRunCompletedV1 event) {
        return validator.validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, jsonMapper.writeValueAsString(event));
    }

    private static ItgcControlRunCompletedV1 controlRun() {
        Instant finishedAt = Instant.parse("2026-12-24T06:00:03Z");
        return new ItgcControlRunCompletedV1()
                .withEventId(UUID.randomUUID())
                .withEventType("ItgcControlRunCompleted")
                .withSchemaVersion(1)
                .withOccurredAt(finishedAt)
                .withCorrelationId(UUID.randomUUID().toString())
                .withActorUserId("system:itgc-sod-01")
                .withPayload(new ItgcControlRunCompletedPayloadV1()
                        .withRunId(UUID.randomUUID())
                        .withControlId("ITGC-SOD-01")
                        .withControlVersion(1)
                        .withBasis("sod-matrix v2")
                        .withOutcome(ItgcControlRunCompletedPayloadV1.Outcome.EFFECTIVE)
                        .withPopulationSize(21)
                        .withSampleSize(10)
                        .withFindingCount(0)
                        .withStartedAt(Instant.parse("2026-12-24T06:00:00Z"))
                        .withFinishedAt(finishedAt));
    }
}
