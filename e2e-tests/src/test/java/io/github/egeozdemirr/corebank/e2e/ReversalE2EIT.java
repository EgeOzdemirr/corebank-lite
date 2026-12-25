package io.github.egeozdemirr.corebank.e2e;

import static io.github.egeozdemirr.corebank.e2e.support.AuditRecords.occurredAt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.BusinessDay;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

/**
 * Reversals through the gateway (ADR-0016): requested by reverser1 with a reason code, decided by checker2, the money
 * moved back by a compensating posting, each step in the audit chain, and both holders notified. The customer sees only
 * that the transfer is REVERSED, never the reversal itself, and the separation of duties holds end to end. No name,
 * TCKN or IBAN of these reversals appears in any log.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ReversalE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    private static final int OK = 200;
    private static final int CREATED = 201;
    private static final int FORBIDDEN = 403;
    private static final int NOT_FOUND = 404;
    private static final int UNPROCESSABLE = 422;
    private static final String OPENING_DEPOSIT = "1000.00";
    private static final String AMOUNT = "250.00";
    private static final String REASON = "WRONG_BENEFICIARY";
    private static final String ID_PLACEHOLDER = "<id>";
    private static final int LAST = Integer.MAX_VALUE;
    /** Every name, TCKN and IBAN this class sends. */
    private static final PersonalData PERSONAL_DATA = new PersonalData();

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final Databases databases = environment.databases();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void approvedReversal_movesTheMoneyBackAndIsAuditedStepByStep() {
        PostedTransfer posted = postedTransfer("Nehir Sentetik İade", "Tolga Sentetik Yanlış");

        Response requested = client.requestReversal(posted.transferId(), REASON);
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(CREATED);
        assertThat(requested.text("status")).isEqualTo("PENDING_APPROVAL");
        String reversalId = requested.text("reversalId");
        assertThat(requested.location()).hasValueSatisfying(location -> assertThat(location)
                .endsWith("/api/v1/transfers/" + posted.transferId() + "/reversals/" + reversalId));

        Response approved = client.approveReversal(posted.transferId(), reversalId);

        assertThat(approved.status()).as(approved.body().toString()).isEqualTo(OK);
        assertThat(approved.text("status")).isEqualTo("POSTED");
        assertThat(balanceOf(posted.sourceAccountId())).isEqualTo(OPENING_DEPOSIT);
        assertThat(balanceOf(posted.targetAccountId())).isEqualTo("0.00");
        assertThat(client.transferSeenByMaker(posted.transferId()).text("status")).isEqualTo("REVERSED");
        Response seenByReviewer = client.reversal(posted.transferId(), reversalId);
        assertThat(seenByReviewer.text("reasonCode")).isEqualTo(REASON);
        assertThat(seenByReviewer.text("requesterUserId")).isEqualTo(client.reverserId());
        assertThat(seenByReviewer.text("checkerUserId")).isEqualTo(client.reversalCheckerId());
        // Three topics, so the chain's order is the order of arrival; the business order is when each occurred.
        await().atMost(EVENTUAL).untilAsserted(() -> {
            List<Map<String, Object>> records = databases.auditRecordsOfCorrelations(requested.correlationId(),
                    approved.correlationId());
            assertThat(records).extracting(record -> record.get("event_type"), record -> record.get("actor_user_id"))
                    .containsExactlyInAnyOrder(Tuple.tuple("TransferReversalRequested", client.reverserId()),
                            Tuple.tuple("TransferReversalApproved", client.reversalCheckerId()),
                            Tuple.tuple("TransferReversed", client.reversalCheckerId()));
            assertThat(occurredAt(records, "TransferReversalRequested"))
                    .isBefore(occurredAt(records, "TransferReversalApproved"));
            // One request approves and reverses, so the two may share an instant.
            assertThat(occurredAt(records, "TransferReversalApproved"))
                    .isBeforeOrEqualTo(occurredAt(records, "TransferReversed"));
        });
        assertChainValid();
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.notificationsOfTransfer(posted.transferId()))
                .extracting(row -> row.get("template") + "/" + row.get("channel") + "/"
                        + row.get("recipient_account_id"))
                .containsExactlyInAnyOrder(
                        "TRANSFER_SENT/EMAIL/" + posted.sourceAccountId(),
                        "TRANSFER_SENT/SMS/" + posted.sourceAccountId(),
                        "TRANSFER_RECEIVED/EMAIL/" + posted.targetAccountId(),
                        "TRANSFER_REVERSAL_CREDITED/EMAIL/" + posted.sourceAccountId(),
                        "TRANSFER_REVERSAL_DEBITED/EMAIL/" + posted.targetAccountId(),
                        "TRANSFER_REVERSAL_DEBITED/SMS/" + posted.targetAccountId()));
        assertKeptForTheControls(posted.transferId(), "TRANSFER", client.makerId(), null);
        assertThat(databases.testedDecision(posted.transferId())).singleElement()
                .satisfies(decision -> assertThat(decision).containsEntry("approval_required", false)
                        .containsEntry("approval_policy_version", 1));
        assertKeptForTheControls(reversalId, "REVERSAL", client.reverserId(), client.reversalCheckerId());
    }

    /** ITGC-APP-01 tests what P1 really publishes: who asked and who checked, nothing else (ADR-0033). */
    private void assertKeptForTheControls(String id, String kind, String requestedBy, String checkedBy) {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.testedDecision(id)).singleElement()
                .satisfies(decision -> assertThat(decision).containsEntry("kind", kind)
                        .containsEntry("requested_by", requestedBy).containsEntry("checked_by", checkedBy)));
    }

    /**
     * The reason code (FRAUD_SUSPECTED among them) and the staff ids must never reach the customer (ADR-0016): the
     * customer gets exactly the answer of a reversal that does not exist, so not even its existence leaks. A 403
     * would tell the customer that there is something to hide.
     */
    @Test
    void customerReadingAReversalOfTheirTransfer_getsTheSameNotFoundAsForNoReversal() {
        PostedTransfer posted = postedTransfer("İpek Sentetik Gizli", "Cem Sentetik Gizli");
        Response requested = client.requestReversal(posted.transferId(), "FRAUD_SUSPECTED");
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(CREATED);
        String reversalId = requested.text("reversalId");
        String unknownReversalId = UUID.randomUUID().toString();

        Response existing = client.reversalSeenByCustomer(posted.transferId(), reversalId);
        Response unknown = client.reversalSeenByCustomer(posted.transferId(), unknownReversalId);

        assertThat(existing.status()).isEqualTo(NOT_FOUND).isNotEqualTo(FORBIDDEN);
        assertThat(existing.text("errorCode")).isEqualTo("REVERSAL_NOT_FOUND");
        assertThat(existing.body().has("reasonCode")).isFalse();
        assertThat(existing.body().toString()).doesNotContain("FRAUD_SUSPECTED", client.reverserId());
        assertThat(existing.body().toString().replace(reversalId, ID_PLACEHOLDER))
                .isEqualTo(unknown.body().toString().replace(unknownReversalId, ID_PLACEHOLDER));
        assertThat(client.transferSeenByMaker(posted.transferId()).text("status")).isEqualTo("POSTED");
    }

    @Test
    void rejectedReversal_leavesTheTransferPostedAndANewRequestIsAccepted() {
        PostedTransfer posted = postedTransfer("Elif Sentetik Ret", "Burak Sentetik Ret");
        Response requested = client.requestReversal(posted.transferId(), REASON);
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(CREATED);
        String reversalId = requested.text("reversalId");

        Response rejected = client.rejectReversal(posted.transferId(), reversalId);

        assertThat(rejected.status()).as(rejected.body().toString()).isEqualTo(OK);
        assertThat(rejected.text("status")).isEqualTo("REJECTED");
        assertThat(rejected.text("rejectionCode")).isEqualTo("REJECTED_BY_CHECKER");
        assertThat(client.transferSeenByMaker(posted.transferId()).text("status")).isEqualTo("POSTED");
        assertThat(balanceOf(posted.sourceAccountId())).isEqualTo("750.00");
        assertThat(balanceOf(posted.targetAccountId())).isEqualTo(AMOUNT);
        await().atMost(EVENTUAL).untilAsserted(() -> {
            List<Map<String, Object>> records = databases.auditRecordsOfCorrelations(requested.correlationId(),
                    rejected.correlationId());
            assertThat(records).extracting(record -> record.get("event_type"), record -> record.get("actor_user_id"))
                    .containsExactlyInAnyOrder(Tuple.tuple("TransferReversalRequested", client.reverserId()),
                            Tuple.tuple("TransferReversalRejected", client.reversalCheckerId()));
            assertThat(occurredAt(records, "TransferReversalRequested"))
                    .isBefore(occurredAt(records, "TransferReversalRejected"));
        });

        Response requestedAgain = client.requestReversal(posted.transferId(), REASON);

        assertThat(requestedAgain.status()).as(requestedAgain.body().toString()).isEqualTo(CREATED);
        assertThat(requestedAgain.text("reversalId")).isNotEqualTo(reversalId);
        assertChainValid();
    }

    /**
     * reverser1 holds no approval role (no synthetic person holds conflicting roles), so transfer-service's role check
     * refuses both decisions before the domain rule REQUESTER_CANNOT_DECIDE_REVERSAL is reached. That rule, the
     * second line of defence, is covered by TransferReversalTest and ReversalServicesTest.
     */
    @Test
    void requesterDecidingTheirOwnReversal_isForbiddenAndItKeepsWaiting() {
        PostedTransfer posted = postedTransfer("Selin Sentetik Talep", "Kerem Sentetik Talep");
        Response requested = client.requestReversal(posted.transferId(), REASON);
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(CREATED);
        String reversalId = requested.text("reversalId");

        Response approval = client.approveReversalAsRequester(posted.transferId(), reversalId);
        Response rejection = client.rejectReversalAsRequester(posted.transferId(), reversalId);

        assertThat(approval.status()).isEqualTo(FORBIDDEN);
        assertThat(approval.text("errorCode")).isEqualTo("FORBIDDEN");
        assertThat(rejection.status()).isEqualTo(FORBIDDEN);
        assertThat(rejection.text("errorCode")).isEqualTo("FORBIDDEN");
        assertThat(client.reversal(posted.transferId(), reversalId).text("status")).isEqualTo("PENDING_APPROVAL");
        assertThat(balanceOf(posted.targetAccountId())).isEqualTo(AMOUNT);
    }

    /** Above the approval threshold (50 000 TRY), so checker1 approved the transfer and may not decide its reversal. */
    @Test
    void transfersCheckerApprovingItsReversal_isRefusedAndMovesNothing() {
        Response source = openAccount("Derya Sentetik Eşik", "70000.00");
        Response target = openAccount("Kaan Sentetik Eşik", null);
        BusinessDay.of(environment).awaitRoomForOneTest();
        Response created = client.createTransfer(source.text("accountId"), target.text("iban"),
                PERSONAL_DATA.remember("Kaan Sentetik Eşik"), "60000.00");
        assertThat(created.status()).as(created.body().toString()).isEqualTo(202);
        String transferId = created.text("transferId");
        Response approvedTransfer = client.approveTransfer(transferId);
        assertThat(approvedTransfer.text("status")).as(approvedTransfer.body().toString()).isEqualTo("POSTED");
        Response requested = client.requestReversal(transferId, "WRONG_AMOUNT");
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(CREATED);
        String reversalId = requested.text("reversalId");

        Response refused = client.approveReversalAsTransferChecker(transferId, reversalId);

        assertThat(refused.status()).isEqualTo(UNPROCESSABLE);
        assertThat(refused.text("errorCode")).isEqualTo("ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL");
        assertThat(client.reversal(transferId, reversalId).text("status")).isEqualTo("PENDING_APPROVAL");
        assertThat(balanceOf(source.text("accountId"))).isEqualTo("10000.00");
        assertThat(balanceOf(target.text("accountId"))).isEqualTo("60000.00");
    }

    @Test
    void customerRequestingAReversal_isForbidden() {
        PostedTransfer posted = postedTransfer("Zeynep Sentetik Müşteri", "Arda Sentetik Müşteri");

        Response refused = client.requestReversalAsCustomer(posted.transferId(), REASON);

        assertThat(refused.status()).isEqualTo(FORBIDDEN);
        assertThat(refused.text("errorCode")).isEqualTo("FORBIDDEN");
        assertThat(client.transferSeenByMaker(posted.transferId()).text("status")).isEqualTo("POSTED");
    }

    /** The lists the management panel reads, through the gateway (ADR-0015, ADR-0016). */
    @Test
    void pendingReversal_isQueuedForStaffAndTheListsShowEachCustomerOnlyTheirOwnTransfers() {
        PostedTransfer posted = postedTransfer("Melis Sentetik Kuyruk", "Onur Sentetik Kuyruk");
        Response requested = client.requestReversal(posted.transferId(), REASON);
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(CREATED);
        String reversalId = requested.text("reversalId");

        Response pending = client.reversalQueue("PENDING_APPROVAL");
        Response refused = client.reversalQueueSeenByCustomer();

        assertThat(pending.status()).as(pending.body().toString()).isEqualTo(OK);
        assertThat(pending.body().get("reversals").findValuesAsString("reversalId")).contains(reversalId);
        assertThat(pending.body().get("reversals").findValuesAsString("status")).containsOnly("PENDING_APPROVAL");
        assertThat(refused.status()).isEqualTo(FORBIDDEN);
        assertThat(client.transfersOfMaker().body().get("transfers").findValuesAsString("transferId"))
                .contains(posted.transferId());
        assertThat(client.transfersOfAnotherCustomer().body().get("transfers").findValuesAsString("transferId"))
                .doesNotContain(posted.transferId());
        assertThat(client.rejectReversal(posted.transferId(), reversalId).status()).isEqualTo(OK);
    }

    @Test
    @Order(LAST)
    void noServiceOrGatewayLogsThePersonalDataOfTheReversals() {
        PERSONAL_DATA.assertNotLogged(environment);
    }

    /** Below the approval threshold, so it is posted at once with no checker. */
    private PostedTransfer postedTransfer(String sourceHolder, String targetHolder) {
        Response source = openAccount(sourceHolder, OPENING_DEPOSIT);
        Response target = openAccount(targetHolder, null);
        Response transfer = client.createTransfer(source.text("accountId"), target.text("iban"),
                PERSONAL_DATA.remember(targetHolder), AMOUNT);
        assertThat(transfer.status()).as(transfer.body().toString()).isEqualTo(CREATED);
        assertThat(transfer.text("status")).isEqualTo("POSTED");
        return new PostedTransfer(transfer.text("transferId"), source.text("accountId"), target.text("accountId"));
    }

    private Response openAccount(String holderName, String openingDeposit) {
        Response account = client.openAccount(PERSONAL_DATA.remember(holderName),
                PERSONAL_DATA.remember(SyntheticTckn.next()), openingDeposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        PERSONAL_DATA.remember(account.text("iban"));
        return account;
    }

    private String balanceOf(String accountId) {
        return client.balance(accountId).body().path("balance").path("amount").asString();
    }

    private void assertChainValid() {
        Response verification = client.verifyAuditTrail();
        assertThat(verification.status()).isEqualTo(OK);
        assertThat(verification.text("status")).as(verification.body().toString()).isEqualTo("VALID");
    }

    private record PostedTransfer(String transferId, String sourceAccountId, String targetAccountId) {
    }
}
