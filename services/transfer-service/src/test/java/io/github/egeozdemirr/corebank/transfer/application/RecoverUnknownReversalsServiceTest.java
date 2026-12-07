package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.application.TransferServicesFixture.RECOVERY_GRACE;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.application.RecoverUnknownPostingsService.RecoveryRound;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalRejection;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversed;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.support.InMemoryReversals;
import io.github.egeozdemirr.corebank.transfer.support.RecordingActorContext.Run;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Retries of reversal postings whose outcome was unknown, under the same reversal id (ADR-0016). */
class RecoverUnknownReversalsServiceTest {

    private static final ReversalPostingOutcome UNKNOWN = new ReversalPostingOutcome.Unknown("UNAVAILABLE");

    private final ReversalServicesFixture fixture = new ReversalServicesFixture();

    @Test
    void unknownOutcome_isPostedByTheRecoveryWithTheSameReversalId() {
        TransferReversal approved = approveWithUnknownOutcome();
        afterGrace();

        RecoveryRound round = fixture.recoveryService.recoverDueReversals();

        assertThat(round).isEqualTo(new RecoveryRound(1, 1));
        assertThat(fixture.stored(approved.id()).status()).isEqualTo(ReversalStatus.POSTED);
        assertThat(fixture.storedTransfer(approved.transferId()).status()).isEqualTo(TransferStatus.REVERSED);
        assertThat(fixture.ledger.calls()).containsExactly(approved.id(), approved.id());
        assertThat(fixture.store.publishedEvents().getLast()).isInstanceOf(TransferReversed.class);
    }

    @Test
    void recovery_runsAsTheSystemUnderTheReversalRequestsCorrelationId() {
        TransferReversal approved = approveWithUnknownOutcome();
        afterGrace();

        fixture.recoveryService.recoverDueReversals();

        assertThat(fixture.transfers.actorContext.runs()).containsExactly(
                new Run(SystemActor.POSTING_RECOVERY, InMemoryReversals.correlationIdOf(approved.id())));
    }

    /** The approving request's own attempt may still be running inside the grace period; recovery leaves it alone. */
    @Test
    void reversalWithinTheGracePeriod_isNotTried() {
        TransferReversal approved = approveWithUnknownOutcome();
        fixture.transfers.clock.setInstant(approvedAt(approved).plus(RECOVERY_GRACE).minusSeconds(1));

        assertThat(fixture.recoveryService.recoverDueReversals()).isEqualTo(new RecoveryRound(0, 0));
        assertThat(fixture.ledger.calls()).containsExactly(approved.id());
    }

    @Test
    void definiteRefusalOnRecovery_rejectsTheReversal() {
        TransferReversal approved = approveWithUnknownOutcome();
        afterGrace();
        fixture.ledger.willAnswer(new ReversalPostingOutcome.Refused(new ReversalRejection("ACCOUNT_NOT_ACTIVE")));

        fixture.recoveryService.recoverDueReversals();

        assertThat(fixture.stored(approved.id()).snapshot().rejection())
                .isEqualTo(new ReversalRejection("ACCOUNT_NOT_ACTIVE"));
        assertThat(fixture.storedTransfer(approved.transferId()).status()).isEqualTo(TransferStatus.POSTED);
    }

    @Test
    void anotherUnknownOutcome_isRememberedAndTriedAfterTheBackoff() {
        TransferReversal approved = approveWithUnknownOutcome();
        afterGrace();
        fixture.ledger.willAnswer(UNKNOWN);

        assertThat(fixture.recoveryService.recoverDueReversals()).isEqualTo(new RecoveryRound(1, 0));
        assertThat(fixture.store.recoveryAttemptsOf(approved.id())).isOne();
        assertThat(fixture.recoveryService.recoverDueReversals()).isEqualTo(new RecoveryRound(0, 0));
    }

    /** Owner addition: once the attempts are used up, a human takes over (RECOVERY_EXHAUSTED) and nothing retries. */
    @Test
    void exhaustedRecovery_putsTheReversalOnTheReviewQueue() {
        TransferReversal approved = approveWithUnknownOutcome();
        int maxAttempts = fixture.transfers.recoveryPolicy.maxAttempts();
        Instant attemptAt = approvedAt(approved).plus(RECOVERY_GRACE);
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            fixture.ledger.willAnswer(UNKNOWN);
            attemptAt = attemptAt.plus(fixture.transfers.recoveryPolicy.backoff().delayAfter(attempt));
            fixture.transfers.clock.setInstant(attemptAt);
            fixture.recoveryService.recoverDueReversals();
        }

        assertThat(fixture.store.recoveryAttemptsOf(approved.id())).isEqualTo(maxAttempts);
        assertThat(fixture.store.reviewReasonOf(approved.id())).contains(ReviewReason.RECOVERY_EXHAUSTED);
        assertThat(fixture.stored(approved.id()).status()).isEqualTo(ReversalStatus.APPROVED);
        fixture.transfers.clock.setInstant(attemptAt.plus(Duration.ofDays(1)));
        assertThat(fixture.recoveryService.recoverDueReversals()).isEqualTo(new RecoveryRound(0, 0));
        assertThat(fixture.ledger.calls()).hasSize(1 + maxAttempts);
    }

    private TransferReversal approveWithUnknownOutcome() {
        TransferReversal requested = fixture.request(fixture.postedWithChecker().id());
        fixture.ledger.willAnswer(UNKNOWN);
        return fixture.approve(requested);
    }

    private void afterGrace() {
        fixture.transfers.clock.setInstant(fixture.transfers.clock.instant().plus(RECOVERY_GRACE).plusSeconds(1));
    }

    private static Instant approvedAt(TransferReversal reversal) {
        return reversal.snapshot().timeline().approved().orElseThrow();
    }
}
