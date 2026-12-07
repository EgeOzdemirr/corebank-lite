package io.github.egeozdemirr.corebank.transfer;

import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.refuseReversalWith;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.grpc.Status;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/** The reversal lifecycle through HTTP, PostgreSQL, the outbox and the fake ledger over gRPC (ADR-0016). */
class ReversalFlowIT extends ReversalApiIntegrationTest {

    private final ContractSchemaValidator validator = new ContractSchemaValidator();

    @Test
    void approvedReversal_movesTheMoneyBackAndReversesTheTransfer() {
        String transferId = postedTransfer();
        MvcTestResult requested = requestReversal(transferId);
        String reversalId = reversalIdOf(requested);
        assertThat(requested).hasStatus(HttpStatus.CREATED);
        assertThat(requested.getResponse().getHeader("Location"))
                .isEqualTo(TRANSFERS + "/" + transferId + "/reversals/" + reversalId);
        assertThat(json(requested).get("requesterUserId").asString()).isEqualTo(REVERSER);

        MvcTestResult approved = decideReversal(transferId, reversalId, "approval", REVERSAL_CHECKER);

        assertThat(approved).hasStatus(HttpStatus.OK);
        assertThat(json(approved).get("status").asString()).isEqualTo("POSTED");
        assertThat(json(approved).get("checkerUserId").asString()).isEqualTo(REVERSAL_CHECKER);
        assertThat(storedStatus(transferId)).isEqualTo("REVERSED");
        assertThat(json(read(transferId, asChecker(CHECKER))).get("status").asString()).isEqualTo("REVERSED");
        assertThat(accountService.reversalRequests()).singleElement().satisfies(request -> {
            assertThat(request.getReversalPostingId()).isEqualTo(reversalId);
            assertThat(request.getOriginalPostingId()).isEqualTo(transferId);
        });
        // The daily limit is not given back by a reversal (ADR-0005, ADR-0016).
        assertThat(reservedToday()).isEqualByComparingTo("60000.00");
    }

    @Test
    void everyReversalEvent_conformsToItsContractAndCarriesBothMakerCheckerPairs() {
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);
        decideReversal(transferId, reversalId, "approval", REVERSAL_CHECKER);

        List<Map<String, Object>> rows = reversalOutboxRowsOf(reversalId);

        assertThat(rows).extracting(row -> row.get("event_type"))
                .containsExactly("TransferReversalRequested", "TransferReversalApproved", "TransferReversed");
        for (Map<String, Object> row : rows) {
            assertConforms(row);
            JsonNode payload = jsonMapper.readTree((String) row.get("payload")).get("payload");
            assertThat(payload.get("transferId").asString()).isEqualTo(transferId);
            assertThat(payload.get("makerUserId").asString()).isEqualTo(MAKER);
            assertThat(payload.get("checkerUserId").asString()).isEqualTo(CHECKER);
            assertThat(payload.get("reversalRequesterUserId").asString()).isEqualTo(REVERSER);
            assertThat(payload.get("reasonCode").asString()).isEqualTo("DUPLICATE_TRANSFER");
            assertThat(row.get("partition_key")).isEqualTo(sourceAccountId);
        }
        JsonNode requested = jsonMapper.readTree((String) rows.getFirst().get("payload"));
        assertThat(requested.get("actorUserId").asString()).isEqualTo(REVERSER);
        assertThat(requested.get("payload").get("reversalCheckerUserId").isNull()).isTrue();
        JsonNode reversed = jsonMapper.readTree((String) rows.getLast().get("payload"));
        assertThat(reversed.get("actorUserId").asString()).isEqualTo(REVERSAL_CHECKER);
        assertThat(reversed.get("payload").get("postingId").asString()).isEqualTo(reversalId);
        assertThat(reversed.get("payload").get("reversalCheckerUserId").asString()).isEqualTo(REVERSAL_CHECKER);
    }

    @Test
    void theTransfersOwnChecker_cannotDecideItsReversal() {
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);

        assertThat(decideReversal(transferId, reversalId, "approval", CHECKER))
                .hasStatus(HttpStatus.UNPROCESSABLE_CONTENT).bodyJson().extractingPath("$.errorCode")
                .isEqualTo("ORIGINAL_CHECKER_CANNOT_DECIDE_REVERSAL");
        assertThat(storedReversalStatus(reversalId)).isEqualTo("PENDING_APPROVAL");
    }

    @Test
    void secondRequestWhileOneIsPending_isRefused() {
        String transferId = postedTransfer();
        pendingReversalOf(transferId);

        assertThat(requestReversal(transferId)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("REVERSAL_ALREADY_ACTIVE");
    }

    /** Owner addition: the database's one-active index covers PENDING_APPROVAL and APPROVED only. */
    @Test
    void newRequestAfterARejectedOne_isAccepted() {
        String transferId = postedTransfer();
        String rejectedId = pendingReversalOf(transferId);
        assertThat(decideReversal(transferId, rejectedId, "rejection", REVERSAL_CHECKER)).hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.rejectionCode").isEqualTo("REJECTED_BY_CHECKER");

        MvcTestResult next = requestReversal(transferId);

        assertThat(next).hasStatus(HttpStatus.CREATED);
        assertThat(reversalIdOf(next)).isNotEqualTo(rejectedId);
        assertThat(storedReversalStatus(rejectedId)).isEqualTo("REJECTED");
        assertThat(storedReversalStatus(reversalIdOf(next))).isEqualTo("PENDING_APPROVAL");
    }

    @Test
    void reversedTransfer_cannotBeReversedAgain() {
        String transferId = postedTransfer();
        decideReversal(transferId, pendingReversalOf(transferId), "approval", REVERSAL_CHECKER);

        assertThat(requestReversal(transferId)).hasStatus(HttpStatus.CONFLICT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("TRANSFER_NOT_REVERSIBLE");
    }

    @Test
    void refusalByTheLedger_rejectsTheReversalAndKeepsTheTransferPosted() {
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);
        accountService.scriptReversalsFor(reversalId,
                refuseReversalWith(Status.Code.FAILED_PRECONDITION, "INSUFFICIENT_FUNDS"));

        MvcTestResult approved = decideReversal(transferId, reversalId, "approval", REVERSAL_CHECKER);

        assertThat(approved).hasStatus(HttpStatus.OK);
        assertThat(json(approved).get("status").asString()).isEqualTo("REJECTED");
        assertThat(json(approved).get("rejectionCode").asString()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(storedStatus(transferId)).isEqualTo("POSTED");
        assertThat(reversalEventOf(reversalId, "TransferReversalRejected").get("payload").get("rejectionCode")
                .asString()).isEqualTo("INSUFFICIENT_FUNDS");
    }

    /** Owner decision: POSTING_ALREADY_REVERSED is flagged for review, the reversal stays APPROVED (202). */
    @Test
    void ledgerReportsTheTransferAlreadyReversed_isFlaggedForReview() {
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);
        accountService.scriptReversalsFor(reversalId,
                refuseReversalWith(Status.Code.ALREADY_EXISTS, "POSTING_ALREADY_REVERSED"));

        assertThat(decideReversal(transferId, reversalId, "approval", REVERSAL_CHECKER))
                .hasStatus(HttpStatus.ACCEPTED);
        assertThat(storedReversalStatus(reversalId)).isEqualTo("APPROVED");
        assertThat(storedStatus(transferId)).isEqualTo("POSTED");
        assertThat(reversalReviewReasonsOf(reversalId)).containsExactly("POSTING_ALREADY_REVERSED");
    }

    /** Owner decision: reasons and staff ids are for reviewers; the customer only sees the transfer REVERSED. */
    @Test
    void reversal_isReadableByReviewersOnly() {
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);

        assertThat(readReversal(transferId, reversalId, asChecker(REVERSAL_CHECKER))).hasStatus(HttpStatus.OK)
                .bodyJson().extractingPath("$.reasonCode").isEqualTo("DUPLICATE_TRANSFER");
        assertThat(readReversal(transferId, reversalId, TestTokens.bearer(TestTokens.reverser(REVERSER))))
                .hasStatus(HttpStatus.OK);
        assertThat(readReversal(transferId, reversalId, asMaker(MAKER))).hasStatus(HttpStatus.NOT_FOUND)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("REVERSAL_NOT_FOUND");
        assertThat(readReversal(UUID.randomUUID().toString(), reversalId, asChecker(REVERSAL_CHECKER)))
                .hasStatus(HttpStatus.NOT_FOUND);
    }

    /** The transfer's row lock and the one-active index let exactly one of two parallel requests through. */
    @RepeatedTest(3)
    void twoRequestsAtTheSameTime_onlyOneIsRecorded() throws Exception {
        String transferId = postedTransfer();
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService reversers = Executors.newFixedThreadPool(2)) {
            Future<MvcTestResult> first = reversers.submit(() -> {
                start.await();
                return requestReversal(transferId);
            });
            Future<MvcTestResult> second = reversers.submit(() -> {
                start.await();
                return requestReversal(transferId);
            });
            start.countDown();

            assertThat(List.of(first.get().getResponse().getStatus(), second.get().getResponse().getStatus()))
                    .containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbcClient.sql("SELECT COUNT(*) FROM transfer_reversal WHERE transfer_id = :id")
                .param("id", UUID.fromString(transferId)).query(Long.class).single()).isOne();
    }

    private void assertConforms(Map<String, Object> row) {
        EventCatalog definition = Arrays.stream(EventCatalog.values())
                .filter(candidate -> candidate.eventType().equals(row.get("event_type")))
                .findFirst().orElseThrow();
        assertThat(row.get("topic")).isEqualTo(definition.topic());
        assertThat(validator.validate(definition, (String) row.get("payload"))).isEmpty();
    }
}
