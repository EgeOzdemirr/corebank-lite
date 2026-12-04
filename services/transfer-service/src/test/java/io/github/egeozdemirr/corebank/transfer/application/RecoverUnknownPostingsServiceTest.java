package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.application.TransferServicesFixture.RECOVERY_GRACE;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownPostingsService.RecoveryRound;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.FailureReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferPosted;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.support.InMemoryTransfers;
import io.github.egeozdemirr.corebank.transfer.support.RecordingActorContext.Run;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Retries of postings whose outcome was unknown, under the same posting id (ADR-0005). */
class RecoverUnknownPostingsServiceTest {

    private static final PostingOutcome UNKNOWN = new PostingOutcome.Unknown("UNAVAILABLE");
    private static final Instant AFTER_GRACE = NOW.plus(RECOVERY_GRACE).plusSeconds(1);

    private final TransferServicesFixture fixture = new TransferServicesFixture();

    @Test
    void unknownOutcome_isPostedByTheRecoveryWithTheSamePostingId() {
        Transfer approved = createWithUnknownOutcome();
        fixture.clock.setInstant(AFTER_GRACE);

        RecoveryRound round = fixture.recoveryService.recoverDuePostings();

        assertThat(round).isEqualTo(new RecoveryRound(1, 1));
        assertThat(fixture.store.stored(approved.id()).status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.ledger.calls()).containsExactly(approved.id(), approved.id());
        assertThat(fixture.store.publishedEvents().getLast()).isInstanceOf(TransferPosted.class);
    }

    @Test
    void recovery_runsAsTheSystemUnderTheRequestsCorrelationId() {
        Transfer approved = createWithUnknownOutcome();
        fixture.clock.setInstant(AFTER_GRACE);

        fixture.recoveryService.recoverDuePostings();

        assertThat(fixture.actorContext.runs()).containsExactly(
                new Run(SystemActor.POSTING_RECOVERY, InMemoryTransfers.correlationIdOf(approved.id())));
        assertThat(SystemActor.POSTING_RECOVERY.principal()).isEqualTo("system:posting-recovery");
    }

    /** The request's own attempt may still be running inside the grace period; recovery leaves it alone. */
    @Test
    void transferWithinTheGracePeriod_isNotTried() {
        Transfer approved = createWithUnknownOutcome();
        fixture.clock.setInstant(NOW.plus(RECOVERY_GRACE).minusSeconds(1));

        assertThat(fixture.recoveryService.recoverDuePostings()).isEqualTo(new RecoveryRound(0, 0));
        assertThat(fixture.ledger.calls()).containsExactly(approved.id());
    }

    @Test
    void definiteRejectionOnRecovery_failsTheTransferAndGivesTheLimitBack() {
        Transfer approved = createWithUnknownOutcome();
        fixture.clock.setInstant(AFTER_GRACE);
        fixture.ledger.willAnswer(new PostingOutcome.Rejected(new FailureReason("INSUFFICIENT_FUNDS")));

        fixture.recoveryService.recoverDuePostings();

        Transfer stored = fixture.store.stored(approved.id());
        assertThat(stored.status()).isEqualTo(TransferStatus.FAILED);
        assertThat(stored.snapshot().failureReason()).isEqualTo(new FailureReason("INSUFFICIENT_FUNDS"));
        assertThat(fixture.usedToday()).isEqualTo(Money.zero(TestTransfers.TRY));
    }

    @Test
    void anotherUnknownOutcome_isRetriedOnlyAfterTheBackoff() {
        Transfer approved = createWithUnknownOutcome();
        fixture.clock.setInstant(AFTER_GRACE);
        fixture.ledger.willAnswer(UNKNOWN);

        assertThat(fixture.recoveryService.recoverDuePostings()).isEqualTo(new RecoveryRound(1, 0));

        assertThat(fixture.store.recoveryAttemptsOf(approved.id())).isOne();
        assertThat(fixture.store.nextRecoveryAttemptOf(approved.id()))
                .contains(AFTER_GRACE.plus(Duration.ofMinutes(1)));
        fixture.clock.setInstant(AFTER_GRACE.plusSeconds(59));
        assertThat(fixture.recoveryService.recoverDuePostings().attempted()).isZero();
        fixture.clock.setInstant(AFTER_GRACE.plusSeconds(60));
        assertThat(fixture.recoveryService.recoverDuePostings()).isEqualTo(new RecoveryRound(1, 1));
        assertThat(fixture.store.stored(approved.id()).status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.usedToday()).isEqualTo(money("100.00"));
    }

    /** After the last allowed attempt a human takes over; the transfer and its limit stay as they are. */
    @Test
    void exhaustedRecovery_flagsTheTransferForReviewAndStopsTrying() {
        Transfer approved = createWithUnknownOutcome();
        Instant attemptAt = AFTER_GRACE;
        for (int attempt = 1; attempt <= fixture.recoveryPolicy.maxAttempts(); attempt++) {
            fixture.ledger.willAnswer(UNKNOWN);
            fixture.clock.setInstant(attemptAt);
            fixture.recoveryService.recoverDuePostings();
            attemptAt = attemptAt.plus(Duration.ofHours(1));
        }
        fixture.clock.setInstant(attemptAt);

        assertThat(fixture.recoveryService.recoverDuePostings().attempted()).isZero();
        assertThat(fixture.store.reviewReasonOf(approved.id())).contains(ReviewReason.RECOVERY_EXHAUSTED);
        assertThat(fixture.store.stored(approved.id()).status()).isEqualTo(TransferStatus.APPROVED);
        assertThat(fixture.ledger.calls()).hasSize(1 + fixture.recoveryPolicy.maxAttempts());
        assertThat(fixture.usedToday()).isEqualTo(money("100.00"));
    }

    @Test
    void transferWithAPostingIdConflict_isNeverRetried() {
        fixture.ledger.willAnswer(new PostingOutcome.IdConflict());
        Transfer approved = fixture.createService.create(fixture.command("100.00"));
        fixture.clock.setInstant(AFTER_GRACE);

        assertThat(fixture.recoveryService.recoverDuePostings().attempted()).isZero();
        assertThat(fixture.ledger.calls()).containsExactly(approved.id());
    }

    @Test
    void transferApprovedByACheckerAfterAnUnknownOutcome_isRecoveredToo() {
        Transfer pending = fixture.createService.create(fixture.command("60000.00"));
        fixture.ledger.willAnswer(UNKNOWN);
        fixture.approveService.approve(new TransferDecisionCommand(pending.id(), CHECKER));
        fixture.clock.setInstant(AFTER_GRACE);

        fixture.recoveryService.recoverDuePostings();

        assertThat(fixture.store.stored(pending.id()).status()).isEqualTo(TransferStatus.POSTED);
    }

    /** Request and recovery can both get an answer; the first one recorded wins, the second changes nothing. */
    @Test
    void secondPostingResult_isIgnored() {
        Transfer approved = createWithUnknownOutcome();
        fixture.recorder.recordPosting(approved.id(), new PostingOutcome.Posted(NOW), NOW);
        int eventsBefore = fixture.store.publishedEvents().size();

        Transfer again = fixture.recorder.recordPosting(approved.id(),
                new PostingOutcome.Rejected(new FailureReason("INSUFFICIENT_FUNDS")), NOW);

        assertThat(again.status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.store.publishedEvents()).hasSize(eventsBefore);
    }

    @Test
    void attempt_refusesATransferThatIsNotApproved() {
        Transfer posted = fixture.createService.create(fixture.command("100.00"));

        assertThatThrownBy(() -> fixture.postingStep.attempt(posted)).isInstanceOf(IllegalArgumentException.class);
    }

    private Transfer createWithUnknownOutcome() {
        fixture.ledger.willAnswer(UNKNOWN);
        Transfer approved = fixture.createService.create(fixture.command("100.00"));
        assertThat(approved.status()).isEqualTo(TransferStatus.APPROVED);
        return approved;
    }
}
