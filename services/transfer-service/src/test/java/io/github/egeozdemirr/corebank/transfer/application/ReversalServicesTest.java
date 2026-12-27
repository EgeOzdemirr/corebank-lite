package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.application.ReversalServicesFixture.REVERSAL_CHECKER;
import static io.github.egeozdemirr.corebank.transfer.application.ReversalServicesFixture.REVERSER;
import static io.github.egeozdemirr.corebank.transfer.application.ReversalServicesFixture.WINDOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.MAKER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.domain.exception.InvalidReversalTransitionException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.OriginalCheckerCannotDecideReversalException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.RequesterCannotDecideReversalException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalAlreadyActiveException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalWindowClosedException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotReversibleException;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalRejection;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversalApproved;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversalRejected;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversalRequested;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversed;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.transfer.support.ScriptedReversalGateway;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Request, approval, rejection and reading of reversals with in-memory ports (ADR-0016). */
class ReversalServicesTest {

    private static final ReversalRejection INSUFFICIENT_FUNDS = new ReversalRejection("INSUFFICIENT_FUNDS");
    private static final Viewer REVIEWER = new Viewer(new Requester(REVERSAL_CHECKER, null, true),
            ViewReason.TRANSACTION_REVIEW);

    private final ReversalServicesFixture fixture = new ReversalServicesFixture();

    @Test
    void request_ofAPostedTransfer_waitsForAChecker() {
        Transfer posted = fixture.postedWithChecker();

        TransferReversal reversal = fixture.request(posted.id());

        assertThat(reversal.status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
        assertThat(fixture.stored(reversal.id()).snapshot().requester()).isEqualTo(REVERSER);
        assertThat(fixture.store.publishedEvents()).hasExactlyElementsOfTypes(TransferReversalRequested.class);
        assertThat(fixture.ledger.calls()).isEmpty();
    }

    @Test
    void request_ofAnUnknownTransfer_isNotFound() {
        assertThatThrownBy(() -> fixture.request(TransferId.newId())).isInstanceOf(TransferNotFoundException.class);
        assertThat(fixture.store.storedCount()).isZero();
    }

    @Test
    void request_ofATransferWaitingForApproval_isRefused() {
        Transfer pending = fixture.transfers.createService.create(
                fixture.transfers.command(ReversalServicesFixture.APPROVED_AMOUNT));

        assertThatThrownBy(() -> fixture.request(pending.id())).isInstanceOf(TransferNotReversibleException.class);
    }

    @Test
    void request_afterTheWindow_isRefused() {
        Transfer posted = fixture.postedWithoutChecker();
        Instant postedAt = posted.snapshot().timeline().postedAt().orElseThrow();
        fixture.transfers.clock.setInstant(postedAt.plus(WINDOW).plusNanos(1000));

        assertThatThrownBy(() -> fixture.request(posted.id())).isInstanceOf(ReversalWindowClosedException.class);
        assertThat(fixture.store.storedCount()).isZero();
    }

    @Test
    void request_whileAnotherIsPending_isRefused() {
        Transfer posted = fixture.postedWithChecker();
        fixture.request(posted.id());

        assertThatThrownBy(() -> fixture.request(posted.id())).isInstanceOf(ReversalAlreadyActiveException.class);
        assertThat(fixture.store.storedCount()).isOne();
    }

    @Test
    void request_whileAnotherIsApprovedWithAnUnknownOutcome_isRefused() {
        Transfer posted = fixture.postedWithChecker();
        fixture.ledger.willAnswer(new ReversalPostingOutcome.Unknown("UNAVAILABLE"));
        fixture.approve(fixture.request(posted.id()));

        assertThatThrownBy(() -> fixture.request(posted.id())).isInstanceOf(ReversalAlreadyActiveException.class);
    }

    /** The one-active rule covers PENDING_APPROVAL and APPROVED only: a rejected reversal does not block a new one. */
    @Test
    void request_afterARejectedReversal_isAccepted() {
        Transfer posted = fixture.postedWithChecker();
        TransferReversal rejected = fixture.rejectService.reject(
                fixture.decision(fixture.request(posted.id()), REVERSAL_CHECKER));

        TransferReversal next = fixture.request(posted.id());

        assertThat(rejected.status()).isEqualTo(ReversalStatus.REJECTED);
        assertThat(next.status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
        assertThat(next.id()).isNotEqualTo(rejected.id());
        assertThat(fixture.store.storedCount()).isEqualTo(2);
    }

    @Test
    void request_afterTheLedgerRefusedTheReversal_isAccepted() {
        Transfer posted = fixture.postedWithChecker();
        fixture.ledger.willAnswer(new ReversalPostingOutcome.Refused(INSUFFICIENT_FUNDS));
        fixture.approve(fixture.request(posted.id()));

        assertThat(fixture.request(posted.id()).status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
    }

    @Test
    void request_ofAReversedTransfer_isRefused() {
        Transfer posted = fixture.postedWithChecker();
        fixture.approve(fixture.request(posted.id()));

        assertThatThrownBy(() -> fixture.request(posted.id())).isInstanceOf(TransferNotReversibleException.class);
    }

    /** Found before any other rule, so a repeated request points to its first result instead of "already active". */
    @Test
    void request_withAKeyThatAlreadyCreatedAReversal_pointsToIt() {
        Transfer posted = fixture.postedWithChecker();
        IdempotencyKey key = TestTransfers.newKey();
        TransferReversal first = fixture.requestService.request(fixture.command(posted.id(), key));

        assertThatThrownBy(() -> fixture.requestService.request(fixture.command(posted.id(), key)))
                .isInstanceOfSatisfying(ReversalIdempotencyKeyAlreadyUsedException.class, used -> {
                    assertThat(used.existingReversal()).isEqualTo(first.id());
                    assertThat(used.transferId()).isEqualTo(posted.id());
                });
        assertThat(fixture.store.storedCount()).isOne();
    }

    @Test
    void approval_movesTheMoneyBackAndReversesTheTransfer() {
        Transfer posted = fixture.postedWithChecker();
        TransferReversal requested = fixture.request(posted.id());
        Money usedBefore = fixture.transfers.usedToday();

        TransferReversal reversal = fixture.approve(requested);

        assertThat(reversal.status()).isEqualTo(ReversalStatus.POSTED);
        assertThat(reversal.snapshot().timeline().posted()).contains(ScriptedReversalGateway.POSTED_AT);
        assertThat(fixture.ledger.calls()).containsExactly(requested.id());
        Transfer reversed = fixture.storedTransfer(posted.id());
        assertThat(reversed.status()).isEqualTo(TransferStatus.REVERSED);
        assertThat(reversed.snapshot().timeline().reversedAt()).contains(ScriptedReversalGateway.POSTED_AT);
        assertThat(fixture.store.publishedEvents()).hasExactlyElementsOfTypes(TransferReversalRequested.class,
                TransferReversalApproved.class, TransferReversed.class);
        // The daily limit is not given back: a REVERSED transfer still counts (ADR-0005, ADR-0016).
        assertThat(fixture.transfers.usedToday()).isEqualTo(usedBefore);
    }

    @Test
    void approvalWithUnknownPostingOutcome_staysApprovedAndTheTransferPosted() {
        Transfer posted = fixture.postedWithChecker();
        fixture.ledger.willAnswer(new ReversalPostingOutcome.Unknown("DEADLINE_EXCEEDED"));

        TransferReversal reversal = fixture.approve(fixture.request(posted.id()));

        assertThat(reversal.status()).isEqualTo(ReversalStatus.APPROVED);
        assertThat(fixture.storedTransfer(posted.id()).status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.store.publishedEvents().getLast()).isInstanceOf(TransferReversalApproved.class);
        assertThat(fixture.store.reviewReasonOf(reversal.id())).isEmpty();
    }

    @Test
    void approvalRefusedByTheLedger_rejectsTheReversalWithTheLedgersCode() {
        Transfer posted = fixture.postedWithChecker();
        fixture.ledger.willAnswer(new ReversalPostingOutcome.Refused(INSUFFICIENT_FUNDS));

        TransferReversal reversal = fixture.approve(fixture.request(posted.id()));

        assertThat(reversal.status()).isEqualTo(ReversalStatus.REJECTED);
        assertThat(reversal.snapshot().rejection()).isEqualTo(INSUFFICIENT_FUNDS);
        assertThat(reversal.snapshot().checker()).isEqualTo(REVERSAL_CHECKER);
        assertThat(fixture.storedTransfer(posted.id()).status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.store.publishedEvents().getLast()).isInstanceOfSatisfying(TransferReversalRejected.class,
                rejected -> assertThat(rejected.rejection()).isEqualTo(INSUFFICIENT_FUNDS));
    }

    @Test
    void reversalIdTakenByAnotherPosting_isFlaggedForReviewAndStaysApproved() {
        Transfer posted = fixture.postedWithChecker();
        fixture.ledger.willAnswer(new ReversalPostingOutcome.IdConflict());

        TransferReversal reversal = fixture.approve(fixture.request(posted.id()));

        assertThat(reversal.status()).isEqualTo(ReversalStatus.APPROVED);
        assertThat(fixture.store.reviewReasonOf(reversal.id())).contains(ReviewReason.POSTING_ID_CONFLICT);
    }

    /** Owner decision: POSTING_ALREADY_REVERSED points to a bug; a human checks the ledger, nothing is retried. */
    @Test
    void transferAlreadyReversedInTheLedger_isFlaggedForReviewAndTheTransferStaysPosted() {
        Transfer posted = fixture.postedWithChecker();
        fixture.ledger.willAnswer(new ReversalPostingOutcome.AlreadyReversed());

        TransferReversal reversal = fixture.approve(fixture.request(posted.id()));

        assertThat(reversal.status()).isEqualTo(ReversalStatus.APPROVED);
        assertThat(fixture.store.reviewReasonOf(reversal.id())).contains(ReviewReason.POSTING_ALREADY_REVERSED);
        assertThat(fixture.storedTransfer(posted.id()).status()).isEqualTo(TransferStatus.POSTED);
    }

    @Test
    void rejection_endsTheReversalWithoutMovingMoney() {
        Transfer posted = fixture.postedWithChecker();

        TransferReversal reversal = fixture.rejectService.reject(
                fixture.decision(fixture.request(posted.id()), REVERSAL_CHECKER));

        assertThat(reversal.status()).isEqualTo(ReversalStatus.REJECTED);
        assertThat(reversal.snapshot().rejection()).isEqualTo(ReversalRejection.REJECTED_BY_CHECKER);
        assertThat(fixture.ledger.calls()).isEmpty();
        assertThat(fixture.storedTransfer(posted.id()).status()).isEqualTo(TransferStatus.POSTED);
    }

    @Test
    void requesterAndTheTransfersChecker_cannotDecide() {
        TransferReversal reversal = fixture.request(fixture.postedWithChecker().id());

        assertThatThrownBy(() -> fixture.approveService.approve(fixture.decision(reversal, REVERSER)))
                .isInstanceOf(RequesterCannotDecideReversalException.class);
        assertThatThrownBy(() -> fixture.rejectService.reject(fixture.decision(reversal, CHECKER)))
                .isInstanceOf(OriginalCheckerCannotDecideReversalException.class);
        assertThat(fixture.stored(reversal.id()).status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
    }

    @Test
    void secondApproval_findsTheReversalPostedAndFails() {
        TransferReversal reversal = fixture.request(fixture.postedWithChecker().id());
        fixture.approve(reversal);

        assertThatThrownBy(() -> fixture.approve(reversal)).isInstanceOf(InvalidReversalTransitionException.class);
        assertThat(fixture.ledger.calls()).hasSize(1);
    }

    @Test
    void decisionOnAReversalOfAnotherTransfer_isNotFound() {
        TransferReversal reversal = fixture.request(fixture.postedWithChecker().id());
        ReversalDecisionCommand wrongTransfer = new ReversalDecisionCommand(TransferId.newId(), reversal.id(),
                REVERSAL_CHECKER);

        assertThatThrownBy(() -> fixture.approveService.approve(wrongTransfer))
                .isInstanceOf(ReversalNotFoundException.class);
        assertThatThrownBy(() -> fixture.rejectService.reject(new ReversalDecisionCommand(reversal.transferId(),
                ReversalId.newId(), REVERSAL_CHECKER))).isInstanceOf(ReversalNotFoundException.class);
    }

    @Test
    void query_showsTheReversalToReviewersOnly() {
        TransferReversal reversal = fixture.request(fixture.postedWithChecker().id());
        Viewer transferMaker = new Viewer(new Requester(MAKER, TestTransfers.CUSTOMER, false), null);

        assertThat(fixture.queryService.getReversal(reversal.transferId(), reversal.id(), REVIEWER))
                .isEqualTo(reversal);
        assertThatThrownBy(() -> fixture.queryService.getReversal(reversal.transferId(), reversal.id(),
                transferMaker)).isInstanceOf(ReversalNotFoundException.class);
        assertThatThrownBy(() -> fixture.queryService.getReversal(TransferId.newId(), reversal.id(), REVIEWER))
                .isInstanceOf(ReversalNotFoundException.class);
    }

    @Test
    void transferWithoutChecker_canBeReversedByAnyOtherChecker() {
        Transfer posted = fixture.postedWithoutChecker();
        TransferReversal reversal = fixture.request(posted.id());

        assertThat(fixture.approveService.approve(fixture.decision(reversal, CHECKER)).status())
                .isEqualTo(ReversalStatus.POSTED);
    }
}
