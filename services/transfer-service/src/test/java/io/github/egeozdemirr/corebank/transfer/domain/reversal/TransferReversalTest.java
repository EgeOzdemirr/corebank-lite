package io.github.egeozdemirr.corebank.transfer.domain.reversal;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.ISTANBUL;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.MAKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.domain.exception.InvalidReversalTransitionException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.OriginalCheckerCannotDecideReversalException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.RequesterCannotDecideReversalException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalWindowClosedException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotReversibleException;
import io.github.egeozdemirr.corebank.transfer.domain.policy.ReversalWindow;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.FailureReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferSnapshot;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TransferReversalTest {

    private static final UserId REVERSER = new UserId("reverser-1");
    private static final UserId REVERSAL_CHECKER = new UserId("checker-2");
    private static final ReversalWindow THIRTY_DAYS = new ReversalWindow(Duration.ofDays(30));
    private static final Instant POSTED_AT = NOW.plusSeconds(60);
    private static final Instant LATER = POSTED_AT.plus(Duration.ofDays(2));
    /** Above the approval threshold of 50,000.00: the transfer has a checker. */
    private static final String APPROVED_AMOUNT = "60000.00";
    /** Up to the threshold: approved automatically, no checker. */
    private static final String AUTOMATIC_AMOUNT = "1000.00";

    @Test
    void request_ofAPostedTransfer_waitsForACheckerAndRecordsTheRequest() {
        TransferSnapshot transfer = posted(APPROVED_AMOUNT);
        ReversalId id = ReversalId.newId();

        TransferReversal reversal = TransferReversal.request(id, transfer, ReversalReason.DUPLICATE_TRANSFER,
                REVERSER, THIRTY_DAYS, LATER);

        ReversalSnapshot state = reversal.snapshot();
        assertThat(state.status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
        assertThat(state.transferId()).isEqualTo(transfer.id());
        assertThat(state.order()).isEqualTo(transfer.order());
        assertThat(state.originalChecker()).isEqualTo(CHECKER);
        assertThat(state.checker()).isNull();
        assertThat(state.timeline()).isEqualTo(ReversalTimeline.requestedAt(LATER));
        assertThat(reversal.pullEvents()).singleElement().isInstanceOfSatisfying(TransferReversalRequested.class,
                event -> {
                    assertThat(event.requestedAt()).isEqualTo(LATER);
                    assertThat(event.details()).isEqualTo(new ReversalDetails(id, transfer.id(), transfer.order(),
                            Optional.of(CHECKER), ReversalReason.DUPLICATE_TRANSFER, REVERSER, Optional.empty()));
                });
        assertThat(reversal.pullEvents()).isEmpty();
    }

    /** The owner's rule for ADR-0016: a REVERSED transfer cannot be reversed again; there is no reversal of one. */
    @Test
    void request_ofAReversedTransfer_isRefused() {
        Transfer transfer = Transfer.restore(posted(APPROVED_AMOUNT));
        transfer.reverse(LATER);

        assertThatThrownBy(() -> TransferReversal.request(ReversalId.newId(), transfer.snapshot(),
                ReversalReason.DUPLICATE_TRANSFER, REVERSER, THIRTY_DAYS, LATER.plusSeconds(1)))
                .isInstanceOf(TransferNotReversibleException.class)
                .hasMessageContaining("REVERSED");
    }

    @Test
    void request_ofATransferThatIsNotPosted_isRefused() {
        Transfer pending = Transfer.request(TransferId.newId(), order(APPROVED_AMOUNT), POLICY, NOW);
        Transfer approved = Transfer.request(TransferId.newId(), order(AUTOMATIC_AMOUNT), POLICY, NOW);
        Transfer failed = Transfer.request(TransferId.newId(), order(AUTOMATIC_AMOUNT), POLICY, NOW);
        failed.markFailed(new FailureReason("INSUFFICIENT_FUNDS"), NOW);

        for (Transfer transfer : List.of(pending, approved, failed)) {
            assertThatThrownBy(() -> TransferReversal.request(ReversalId.newId(), transfer.snapshot(),
                    ReversalReason.CUSTOMER_REQUEST, REVERSER, THIRTY_DAYS, LATER))
                    .as(transfer.status().name())
                    .isInstanceOf(TransferNotReversibleException.class);
        }
    }

    @Test
    void request_onTheLastInstantOfTheWindow_isAccepted() {
        TransferReversal reversal = TransferReversal.request(ReversalId.newId(), posted(AUTOMATIC_AMOUNT),
                ReversalReason.WRONG_AMOUNT, REVERSER, THIRTY_DAYS, POSTED_AT.plus(Duration.ofDays(30)));

        assertThat(reversal.status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
    }

    @Test
    void request_oneSecondAfterTheWindow_isRefused() {
        Instant tooLate = POSTED_AT.plus(Duration.ofDays(30)).plusSeconds(1);

        assertThatThrownBy(() -> TransferReversal.request(ReversalId.newId(), posted(AUTOMATIC_AMOUNT),
                ReversalReason.WRONG_AMOUNT, REVERSER, THIRTY_DAYS, tooLate))
                .isInstanceOf(ReversalWindowClosedException.class)
                .hasMessageContaining("30 days");
    }

    @Test
    void approve_byAnotherChecker_recordsTheApproval() {
        TransferReversal reversal = requested(APPROVED_AMOUNT);
        reversal.pullEvents();

        reversal.approve(REVERSAL_CHECKER, LATER.plusSeconds(5));

        ReversalSnapshot state = reversal.snapshot();
        assertThat(state.status()).isEqualTo(ReversalStatus.APPROVED);
        assertThat(state.checker()).isEqualTo(REVERSAL_CHECKER);
        assertThat(state.timeline().approved()).contains(LATER.plusSeconds(5));
        assertThat(reversal.pullEvents()).singleElement().isInstanceOfSatisfying(TransferReversalApproved.class,
                event -> {
                    assertThat(event.details().checker()).contains(REVERSAL_CHECKER);
                    assertThat(event.details().originalChecker()).contains(CHECKER);
                    assertThat(event.occurredAt()).isEqualTo(LATER.plusSeconds(5));
                });
    }

    @Test
    void requester_cannotApproveOrRejectTheirOwnReversal() {
        TransferReversal reversal = requested(APPROVED_AMOUNT);

        assertThatThrownBy(() -> reversal.approve(REVERSER, LATER))
                .isInstanceOf(RequesterCannotDecideReversalException.class);
        assertThatThrownBy(() -> reversal.reject(REVERSER, LATER))
                .isInstanceOf(RequesterCannotDecideReversalException.class);
        assertThat(reversal.status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
        assertThat(reversal.pullEvents()).hasSize(1);
    }

    /** Owner's decision: whoever approved the payment cannot approve (or reject) its undoing. */
    @Test
    void checkerOfTheReversedTransfer_cannotDecideTheReversal() {
        TransferReversal reversal = requested(APPROVED_AMOUNT);

        assertThatThrownBy(() -> reversal.approve(CHECKER, LATER))
                .isInstanceOf(OriginalCheckerCannotDecideReversalException.class);
        assertThatThrownBy(() -> reversal.reject(CHECKER, LATER))
                .isInstanceOf(OriginalCheckerCannotDecideReversalException.class);
        assertThat(reversal.status()).isEqualTo(ReversalStatus.PENDING_APPROVAL);
    }

    /** Below the threshold nobody approved the transfer, so only the requester is excluded. */
    @Test
    void reversalOfAnAutomaticallyApprovedTransfer_mayBeApprovedByAnyOtherUser() {
        TransferReversal reversal = requested(AUTOMATIC_AMOUNT);

        reversal.approve(CHECKER, LATER);

        assertThat(reversal.status()).isEqualTo(ReversalStatus.APPROVED);
        assertThat(reversal.snapshot().originalChecker()).isNull();
    }

    /** The maker of the reversed transfer is not excluded by the reversal rules; roles keep customers out. */
    @Test
    void makerOfTheReversedTransfer_isNotExcludedByTheReversal() {
        TransferReversal reversal = requested(APPROVED_AMOUNT);

        reversal.approve(MAKER, LATER);

        assertThat(reversal.status()).isEqualTo(ReversalStatus.APPROVED);
    }

    @Test
    void reject_byAChecker_endsTheReversalWithoutMovingMoney() {
        TransferReversal reversal = requested(APPROVED_AMOUNT);
        reversal.pullEvents();

        reversal.reject(REVERSAL_CHECKER, LATER);

        ReversalSnapshot state = reversal.snapshot();
        assertThat(state.status()).isEqualTo(ReversalStatus.REJECTED);
        assertThat(state.rejection()).isEqualTo(ReversalRejection.REJECTED_BY_CHECKER);
        assertThat(state.checker()).isEqualTo(REVERSAL_CHECKER);
        assertThat(state.timeline().rejected()).contains(LATER);
        assertThat(reversal.pullEvents()).singleElement().isInstanceOfSatisfying(TransferReversalRejected.class,
                event -> {
                    assertThat(event.rejection()).isEqualTo(ReversalRejection.REJECTED_BY_CHECKER);
                    assertThat(event.details().checker()).contains(REVERSAL_CHECKER);
                });
    }

    @Test
    void markPosted_afterApproval_recordsTheReversal() {
        TransferReversal reversal = approvedReversal();

        reversal.markPosted(LATER.plusSeconds(10));

        ReversalSnapshot state = reversal.snapshot();
        assertThat(state.status()).isEqualTo(ReversalStatus.POSTED);
        assertThat(state.timeline().posted()).contains(LATER.plusSeconds(10));
        assertThat(reversal.pullEvents()).singleElement().isInstanceOfSatisfying(TransferReversed.class, event -> {
            assertThat(event.details().reversalId()).isEqualTo(reversal.id());
            assertThat(event.details().checker()).contains(REVERSAL_CHECKER);
            assertThat(event.reversedAt()).isEqualTo(LATER.plusSeconds(10));
        });
    }

    @Test
    void markRefusedByLedger_afterApproval_rejectsWithTheLedgersCode() {
        TransferReversal reversal = approvedReversal();

        reversal.markRefusedByLedger(new ReversalRejection("INSUFFICIENT_FUNDS"), LATER.plusSeconds(10));

        assertThat(reversal.snapshot().rejection()).isEqualTo(new ReversalRejection("INSUFFICIENT_FUNDS"));
        assertThat(reversal.snapshot().checker()).isEqualTo(REVERSAL_CHECKER);
        assertThat(reversal.pullEvents()).singleElement().isInstanceOfSatisfying(TransferReversalRejected.class,
                event -> assertThat(event.rejection().code()).isEqualTo("INSUFFICIENT_FUNDS"));
    }

    @Test
    void markRefusedByLedger_withTheCheckersCode_isAProgrammingError() {
        TransferReversal reversal = approvedReversal();

        assertThatIllegalArgumentException().isThrownBy(() ->
                reversal.markRefusedByLedger(ReversalRejection.REJECTED_BY_CHECKER, LATER));
    }

    @Test
    void invalidSteps_throwAndChangeNothing() {
        TransferReversal pending = requested(APPROVED_AMOUNT);
        assertThatThrownBy(() -> pending.markPosted(LATER)).isInstanceOf(InvalidReversalTransitionException.class);
        assertThatThrownBy(() -> pending.markRefusedByLedger(new ReversalRejection("INSUFFICIENT_FUNDS"), LATER))
                .isInstanceOf(InvalidReversalTransitionException.class);

        TransferReversal approved = approvedReversal();
        assertThatThrownBy(() -> approved.approve(new UserId("checker-3"), LATER))
                .isInstanceOf(InvalidReversalTransitionException.class);
        assertThatThrownBy(() -> approved.reject(new UserId("checker-3"), LATER))
                .isInstanceOf(InvalidReversalTransitionException.class);

        approved.markPosted(LATER);
        assertThatThrownBy(() -> approved.markPosted(LATER)).isInstanceOf(InvalidReversalTransitionException.class);
        assertThatThrownBy(() -> approved.markRefusedByLedger(new ReversalRejection("ACCOUNT_NOT_ACTIVE"), LATER))
                .isInstanceOf(InvalidReversalTransitionException.class);
        assertThat(approved.status()).isEqualTo(ReversalStatus.POSTED);
    }

    @Test
    void restore_returnsTheStoredStateWithoutEvents() {
        TransferReversal original = approvedReversal();

        TransferReversal restored = TransferReversal.restore(original.snapshot());

        assertThat(restored.snapshot()).isEqualTo(original.snapshot());
        assertThat(restored).isEqualTo(original).hasSameHashCodeAs(original);
        assertThat(restored.pullEvents()).isEmpty();
        assertThat(restored.toString()).contains(original.id().toString(), "APPROVED");
    }

    private static TransferReversal requested(String amount) {
        return TransferReversal.request(ReversalId.newId(), posted(amount), ReversalReason.WRONG_BENEFICIARY,
                REVERSER, THIRTY_DAYS, LATER);
    }

    private static TransferReversal approvedReversal() {
        TransferReversal reversal = requested(APPROVED_AMOUNT);
        reversal.approve(REVERSAL_CHECKER, LATER);
        reversal.pullEvents();
        return reversal;
    }

    /** A posted transfer; above the threshold it was approved by {@code CHECKER}, the maker being {@code MAKER}. */
    private static TransferSnapshot posted(String amount) {
        Transfer transfer = Transfer.request(TransferId.newId(), order(amount), POLICY, NOW);
        if (transfer.status() == TransferStatus.PENDING_APPROVAL) {
            transfer.approve(CHECKER, ISTANBUL, NOW);
        }
        transfer.markPosted(POSTED_AT);
        return transfer.snapshot();
    }
}
