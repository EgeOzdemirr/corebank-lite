package io.github.egeozdemirr.corebank.transfer;

import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.failWith;
import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.posted;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Timestamp;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.PostTransferResponse;
import io.grpc.Status;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** Idempotency end to end with Redis: a repeated request never creates, posts or reserves twice (ADR-0006). */
class TransferIdempotencyIT extends TransferApiIntegrationTest {

    @Test
    void repeatedCreate_getsTheSameResponseAndCreatesOneTransfer() throws Exception {
        String key = UUID.randomUUID().toString();

        MvcTestResult first = create(MAKER, createBody("100.00"), key);
        MvcTestResult repeated = create(MAKER, createBody("100.00"), key);

        assertThat(first).hasStatus(HttpStatus.CREATED);
        assertThat(repeated).hasStatus(HttpStatus.CREATED).hasHeader("Idempotent-Replayed", "true")
                .hasHeader("Location", first.getResponse().getHeader("Location"));
        assertThat(repeated.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(transfersOfSource()).isOne();
        assertThat(accountService.postingRequests()).hasSize(1);
        assertThat(reservedToday()).isEqualByComparingTo("100.00");
    }

    @Test
    void sameKeyWithAnotherBody_isRefusedAndCreatesNothing() {
        String key = UUID.randomUUID().toString();
        create(MAKER, createBody("100.00"), key);

        assertThat(create(MAKER, createBody("100.01"), key)).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(transfersOfSource()).isOne();
    }

    /**
     * The owner's case: the posting's outcome is unknown, the client gets 202 and retries with the same key. It gets
     * the stored 202 again; no second transfer, no second posting, no second reservation.
     */
    @Test
    void retryAfterAnUnknownPostingOutcome_getsTheStored202AndCreatesNoSecondTransfer() throws Exception {
        accountService.scriptPostings(failWith(Status.Code.INTERNAL, "INTERNAL_ERROR"));
        String key = UUID.randomUUID().toString();

        MvcTestResult first = create(MAKER, createBody("100.00"), key);
        MvcTestResult retry = create(MAKER, createBody("100.00"), key);

        assertThat(first).hasStatus(HttpStatus.ACCEPTED);
        assertThat(json(first).get("status").asString()).isEqualTo("APPROVED");
        assertThat(retry).hasStatus(HttpStatus.ACCEPTED).hasHeader("Idempotent-Replayed", "true")
                .hasHeader("Location", first.getResponse().getHeader("Location"));
        assertThat(retry.getResponse().getContentAsString()).isEqualTo(first.getResponse().getContentAsString());
        assertThat(transfersOfSource()).isOne();
        assertThat(accountService.postingRequests()).hasSize(1);
        assertThat(reservedToday()).isEqualByComparingTo("100.00");
    }

    /** Nothing was recorded (account-service unreachable), so the key is free for the same request again. */
    @Test
    void serverErrorBeforeAnythingIsRecorded_releasesTheKey() {
        String key = UUID.randomUUID().toString();
        accountService.makeLookupsUnavailable();
        assertThat(create(MAKER, createBody("100.00"), key)).hasStatus(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(transfersOfSource()).isZero();

        accountService.makeLookupsAvailable();
        MvcTestResult retry = create(MAKER, createBody("100.00"), key);

        assertThat(retry).hasStatus(HttpStatus.CREATED);
        assertThat(retry.getResponse().getHeader("Idempotent-Replayed")).isNull();
        assertThat(transfersOfSource()).isOne();
    }

    /**
     * A 5xx after the transfer was committed: the key is kept with that response, so a retry cannot create a second
     * transfer. (account-service answers with a timestamp no Instant can hold, which fails after the first commit.)
     */
    @Test
    void serverErrorAfterACommit_keepsTheKeyAndReplaysTheError() {
        accountService.scriptPostings((request, response) -> {
            response.onNext(PostTransferResponse.newBuilder().setPostingId(request.getPostingId())
                    .setPostedAt(Timestamp.newBuilder().setSeconds(Long.MAX_VALUE)).build());
            response.onCompleted();
        });
        String key = UUID.randomUUID().toString();

        assertThat(create(MAKER, createBody("100.00"), key)).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        MvcTestResult retry = create(MAKER, createBody("100.00"), key);

        assertThat(retry).hasStatus(HttpStatus.INTERNAL_SERVER_ERROR).hasHeader("Idempotent-Replayed", "true");
        assertThat(transfersOfSource()).isOne();
        assertThat(accountService.postingRequests()).hasSize(1);
    }

    /** Two identical requests at once: the second finds the first still running and gets 409, nothing else. */
    @Test
    void concurrentIdenticalRequests_onlyOneIsProcessed() throws Exception {
        CountDownLatch secondAnswered = new CountDownLatch(1);
        accountService.scriptPostings((request, response) -> {
            awaitQuietly(secondAnswered);
            posted().answer(request, response);
        });
        String key = UUID.randomUUID().toString();

        try (ExecutorService clients = Executors.newFixedThreadPool(1)) {
            Future<MvcTestResult> first = clients.submit(() -> create(MAKER, createBody("100.00"), key));
            waitUntilClaimed();
            MvcTestResult second = create(MAKER, createBody("100.00"), key);
            secondAnswered.countDown();

            assertThat(second).hasStatus(HttpStatus.CONFLICT).hasHeader("Retry-After", "1")
                    .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_REQUEST_IN_PROGRESS");
            assertThat(first.get()).hasStatus(HttpStatus.CREATED);
        }
        assertThat(transfersOfSource()).isOne();
        assertThat(accountService.postingRequests()).hasSize(1);
    }

    @Test
    void repeatedApproval_isReplayedInsteadOfFailingOnTheStateMachine() {
        String transferId = transferIdOf(create("60000.00"));
        String key = UUID.randomUUID().toString();

        MvcTestResult first = approveWithKey(transferId, key);
        MvcTestResult repeated = approveWithKey(transferId, key);

        assertThat(first).hasStatus(HttpStatus.OK);
        assertThat(repeated).hasStatus(HttpStatus.OK).hasHeader("Idempotent-Replayed", "true");
        assertThat(accountService.postingRequests()).hasSize(1);
    }

    private MvcTestResult approveWithKey(String transferId, String key) {
        return mvc.post().uri(TRANSFERS + "/{id}/approval", transferId)
                .header(HttpHeaders.AUTHORIZATION, asChecker(CHECKER))
                .header(IDEMPOTENCY_KEY_HEADER, key).exchange();
    }

    /** The first request has claimed its key once its transfer row exists (it is recorded before the posting). */
    private void waitUntilClaimed() throws InterruptedException {
        for (int attempt = 0; attempt < 100 && transfersOfSource() == 0; attempt++) {
            TimeUnit.MILLISECONDS.sleep(20);
        }
        assertThat(transfersOfSource()).as("first request recorded its transfer").isOne();
    }

    private static void awaitQuietly(CountDownLatch latch) {
        try {
            latch.await(250, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
