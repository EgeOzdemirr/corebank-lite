package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.infrastructure.scheduling.ApprovalExpiryJob;
import io.github.egeozdemirr.corebank.transfer.support.OutboxMessages;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/**
 * The daily approval expiry job against PostgreSQL, through its ShedLock proxy (ADR-0008). Other test classes share
 * the database, so assertions look at this test's transfers only, never at the total count.
 */
class ApprovalExpiryJobIT extends TransferApiIntegrationTest {

    private static final String CORRELATION_HEADER = "X-Correlation-Id";
    private static final LocalDate REQUEST_DAY = TestTransfers.ISTANBUL.businessDayOf(TestTransfers.NOW);

    @Autowired
    ApprovalExpiryJob job;

    @Autowired
    MeterRegistry meters;

    /**
     * lockAtLeastFor keeps a finished run's lock for a minute; each test starts as on a new day. The row is released,
     * not deleted: ShedLock remembers that it inserted the row and from then on only updates it.
     */
    @BeforeEach
    void releaseTheJobLock() {
        holdLockUntil("2000-01-01 00:00:00", "earlier-run");
    }

    @Test
    void overdueApproval_isExpiredByTheSystemUnderTheRequestsCorrelationId() {
        String correlationId = "trace-" + UUID.randomUUID();
        String transferId = createPending(correlationId);
        clock.setInstant(TestTransfers.NEXT_BUSINESS_DAY);
        long successesBefore = runs("success");

        job.expireOverdueApprovals();

        assertThat(runs("success")).isEqualTo(successesBefore + 1);
        assertThat(lastSuccess()).isEqualTo(TestTransfers.NEXT_BUSINESS_DAY.getEpochSecond());
        Map<String, Object> stored = jdbcClient.sql(
                        "SELECT status, failure_code, checker_user_id FROM transfer WHERE id = :id")
                .param("id", UUID.fromString(transferId)).query().singleRow();
        assertThat(stored).containsEntry("status", "FAILED").containsEntry("failure_code", "APPROVAL_EXPIRED");
        assertThat(stored.get("checker_user_id")).isNull();
        JsonNode event = failedEventOf(transferId);
        assertThat(event.get("actorUserId").asString()).isEqualTo("system:approval-expiry");
        assertThat(event.get("correlationId").asString()).isEqualTo(correlationId);
        assertThat(event.get("payload").get("checkerUserId").isNull()).isTrue();
        assertThat(reservedOnRequestDay()).isEqualByComparingTo("0.00");
    }

    @Test
    void approvalStillWithinItsDay_isNotTouched() {
        String transferId = createPending("trace-" + UUID.randomUUID());
        clock.setInstant(TestTransfers.NEXT_BUSINESS_DAY.minusNanos(1_000));

        job.expireOverdueApprovals();

        assertThat(storedStatus(transferId)).isEqualTo("PENDING_APPROVAL");
        assertThat(reservedOnRequestDay()).isEqualByComparingTo("60000.00");
    }

    /**
     * Another instance holds the lock: this instance skips the run instead of expiring the same transfers. The skip is
     * no run at all in the job metrics, neither a success nor a failure (ADR-0018).
     */
    @Test
    void runWhileAnotherInstanceHoldsTheLock_doesNothing() {
        String transferId = createPending("trace-" + UUID.randomUUID());
        clock.setInstant(TestTransfers.NEXT_BUSINESS_DAY);
        holdLockUntil("2999-01-01 00:00:00", "other-instance");
        long successesBefore = runs("success");
        long failuresBefore = runs("failure");

        job.expireOverdueApprovals();

        assertThat(storedStatus(transferId)).isEqualTo("PENDING_APPROVAL");
        assertThat(outboxEventsOf(transferId, "TransferFailed")).isZero();
        assertThat(runs("success")).isEqualTo(successesBefore);
        assertThat(runs("failure")).isEqualTo(failuresBefore);
    }

    @Test
    void finishedRun_keepsItsLockForAWhile() {
        job.expireOverdueApprovals();

        Boolean heldForAMinute = jdbcClient.sql("SELECT lock_until - locked_at >= interval '1 minute' "
                        + "FROM shedlock WHERE name = 'approval-expiry'")
                .query(Boolean.class).single();
        assertThat(heldForAMinute).isTrue();
    }

    private long runs(String outcome) {
        return meters.get("corebank.jobs.run").tag("task", "approval-expiry").tag("outcome", outcome).timer().count();
    }

    private long lastSuccess() {
        return (long) meters.get("corebank.jobs.last.success").tag("task", "approval-expiry").gauge().value();
    }

    private void holdLockUntil(String lockUntil, String lockedBy) {
        jdbcClient.sql("""
                INSERT INTO shedlock (name, lock_until, locked_at, locked_by)
                VALUES ('approval-expiry', CAST(:lockUntil AS timestamp), timestamp '2000-01-01 00:00:00', :lockedBy)
                ON CONFLICT (name) DO UPDATE SET lock_until = EXCLUDED.lock_until, locked_at = EXCLUDED.locked_at,
                                                 locked_by = EXCLUDED.locked_by
                """).param("lockUntil", lockUntil).param("lockedBy", lockedBy).update();
    }

    private String createPending(String correlationId) {
        String transferId = transferIdOf(mvc.post().uri(TRANSFERS).header(HttpHeaders.AUTHORIZATION, asMaker(MAKER))
                .header(IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString())
                .header(CORRELATION_HEADER, correlationId)
                .contentType(MediaType.APPLICATION_JSON).content(createBody("60000.00")).exchange());
        assertThat(storedStatus(transferId)).isEqualTo("PENDING_APPROVAL");
        return transferId;
    }

    private JsonNode failedEventOf(String transferId) {
        return jsonMapper.readTree(new OutboxMessages(jdbcClient, cipher).single(UUID.fromString(transferId),
                "TransferFailed"));
    }

    private BigDecimal reservedOnRequestDay() {
        return jdbcClient.sql("SELECT reserved FROM daily_transfer_usage WHERE source_account_id = :id "
                        + "AND business_day = :day")
                .param("id", UUID.fromString(sourceAccountId)).param("day", REQUEST_DAY)
                .query(BigDecimal.class).single();
    }
}
