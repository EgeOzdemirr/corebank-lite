package io.github.egeozdemirr.corebank.transfer;

import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.failWith;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling.PostingRecoveryJob;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.grpc.Status;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * The posting recovery job against PostgreSQL and the scripted account-service, through its ShedLock proxy
 * (ADR-0005, ADR-0008). Other test classes share the database and may leave APPROVED transfers behind, so assertions
 * look at this test's transfer only.
 */
class PostingRecoveryJobIT extends TransferApiIntegrationTest {

    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private static final Instant AFTER_GRACE = TestTransfers.NOW.plusSeconds(31);
    private static final int MAX_ATTEMPTS = 10;

    @Autowired
    PostingRecoveryJob job;

    /** Released, not deleted: ShedLock remembers that it inserted the row and from then on only updates it. */
    @BeforeEach
    void releaseTheJobLock() {
        holdLockUntil("2000-01-01 00:00:00", "earlier-run");
    }

    @Test
    void unknownOutcome_isPostedLaterBySystemUnderTheRequestsCorrelationId() {
        String correlationId = "trace-" + UUID.randomUUID();
        String transferId = createWithUnknownOutcome(correlationId);
        clock.setInstant(AFTER_GRACE);

        job.recoverDuePostings();

        assertThat(storedStatus(transferId)).isEqualTo("POSTED");
        assertThat(postingRequestsFor(transferId)).isEqualTo(2);
        JsonNode event = eventOf(transferId, "TransferPosted");
        assertThat(event.get("actorUserId").asString()).isEqualTo("system:posting-recovery");
        assertThat(event.get("correlationId").asString()).isEqualTo(correlationId);
        assertThat(reservedToday()).isEqualByComparingTo("100.00");
    }

    @Test
    void transferWithinTheGracePeriod_isLeftToTheRequest() {
        String transferId = createWithUnknownOutcome("trace-" + UUID.randomUUID());
        clock.setInstant(TestTransfers.NOW.plusSeconds(29));

        job.recoverDuePostings();

        assertThat(storedStatus(transferId)).isEqualTo("APPROVED");
        assertThat(postingRequestsFor(transferId)).isOne();
    }

    @Test
    void anotherUnknownOutcome_isRememberedAndRetriedAfterTheBackoff() {
        String transferId = createWithUnknownOutcome("trace-" + UUID.randomUUID());
        clock.setInstant(AFTER_GRACE);
        accountService.scriptPostingsFor(transferId, failWith(Status.Code.INTERNAL, "INTERNAL_ERROR"));

        job.recoverDuePostings();

        Map<String, Object> recovery = recoveryRowOf(transferId);
        assertThat(recovery).containsEntry("attempts", 1);
        assertThat(((Timestamp) recovery.get("next_attempt_at")).toInstant())
                .isEqualTo(AFTER_GRACE.plus(Duration.ofMinutes(1)));
        clock.setInstant(AFTER_GRACE.plusSeconds(59));
        job.recoverDuePostings();
        assertThat(postingRequestsFor(transferId)).isEqualTo(2);
        clock.setInstant(AFTER_GRACE.plusSeconds(60));
        job.recoverDuePostings();
        assertThat(storedStatus(transferId)).isEqualTo("POSTED");
    }

    @Test
    void lastAttemptWithoutAnswer_flagsTheTransferForReviewAndStops() {
        String transferId = createWithUnknownOutcome("trace-" + UUID.randomUUID());
        clock.setInstant(AFTER_GRACE);
        jdbcClient.sql("""
                INSERT INTO transfer_posting_recovery (transfer_id, attempts, last_attempt_at, next_attempt_at)
                VALUES (:id, :attempts, :at, :at)
                """).param("id", UUID.fromString(transferId)).param("attempts", MAX_ATTEMPTS - 1)
                .param("at", Timestamp.from(TestTransfers.NOW)).update();
        accountService.scriptPostingsFor(transferId, failWith(Status.Code.INTERNAL, "INTERNAL_ERROR"));

        job.recoverDuePostings();
        clock.setInstant(AFTER_GRACE.plus(Duration.ofDays(1)));
        job.recoverDuePostings();

        assertThat(storedStatus(transferId)).isEqualTo("APPROVED");
        assertThat(reviewReasonsOf(transferId)).containsExactly("RECOVERY_EXHAUSTED");
        assertThat(recoveryRowOf(transferId)).containsEntry("attempts", MAX_ATTEMPTS);
        assertThat(postingRequestsFor(transferId)).isEqualTo(2);
    }

    /** Another instance holds the lock: this instance skips the run instead of posting the same transfers. */
    @Test
    void runWhileAnotherInstanceHoldsTheLock_doesNothing() {
        String transferId = createWithUnknownOutcome("trace-" + UUID.randomUUID());
        clock.setInstant(AFTER_GRACE);
        holdLockUntil("2999-01-01 00:00:00", "other-instance");

        job.recoverDuePostings();

        assertThat(storedStatus(transferId)).isEqualTo("APPROVED");
        assertThat(postingRequestsFor(transferId)).isOne();
    }

    private String createWithUnknownOutcome(String correlationId) {
        accountService.scriptPostings(failWith(Status.Code.INTERNAL, "INTERNAL_ERROR"));
        MvcTestResult result = mvc.post().uri(TRANSFERS).header(HttpHeaders.AUTHORIZATION, asMaker(MAKER))
                .header(IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .header(CORRELATION_HEADER, correlationId)
                .contentType(MediaType.APPLICATION_JSON).content(createBody("100.00")).exchange();
        assertThat(result).hasStatus(HttpStatus.ACCEPTED);
        return transferIdOf(result);
    }

    private long postingRequestsFor(String transferId) {
        return accountService.postingRequests().stream()
                .filter(request -> request.getPostingId().equals(transferId)).count();
    }

    private JsonNode eventOf(String transferId, String eventType) {
        return jsonMapper.readTree(jdbcClient.sql("SELECT payload::text FROM outbox_event WHERE aggregate_id = :id "
                        + "AND event_type = :type")
                .param("id", UUID.fromString(transferId)).param("type", eventType).query(String.class).single());
    }

    private Map<String, Object> recoveryRowOf(String transferId) {
        return jdbcClient.sql("SELECT attempts, next_attempt_at FROM transfer_posting_recovery WHERE transfer_id = :id")
                .param("id", UUID.fromString(transferId)).query().singleRow();
    }

    private List<String> reviewReasonsOf(String transferId) {
        return jdbcClient.sql("SELECT reason FROM transfer_review WHERE transfer_id = :id")
                .param("id", UUID.fromString(transferId)).query(String.class).list();
    }

    private void holdLockUntil(String lockUntil, String lockedBy) {
        jdbcClient.sql("""
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES ('posting-recovery', CAST(:lockUntil AS timestamp), timestamp '2000-01-01 00:00:00', :lockedBy)
                ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_at = EXCLUDED.locked_at,
                                                 locked_by = EXCLUDED.locked_by
                """).param("lockUntil", lockUntil).param("lockedBy", lockedBy).update();
    }
}
