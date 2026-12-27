package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.MAKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.money;

import io.github.egeozdemirr.corebank.transfer.domain.policy.ReversalWindow;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalReason;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.support.InMemoryReversals;
import io.github.egeozdemirr.corebank.transfer.support.ScriptedReversalGateway;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.time.Duration;

/** The reversal services wired to in-memory fakes, next to the transfer services that make the transfers to reverse. */
final class ReversalServicesFixture {

    static final Duration WINDOW = Duration.ofDays(30);
    static final UserId REVERSER = new UserId("reverser-1");
    static final UserId REVERSAL_CHECKER = new UserId("checker-2");
    /** Above the approval threshold of 50,000.00, so the transfer has a checker. */
    static final String APPROVED_AMOUNT = "60000.00";
    /** Up to the approval threshold, so the transfer is posted without a checker. */
    static final String SMALL_AMOUNT = "100.00";

    final TransferServicesFixture transfers = new TransferServicesFixture();
    final InMemoryReversals store = new InMemoryReversals();
    final ScriptedReversalGateway ledger = new ScriptedReversalGateway();

    final ReversalRecorder recorder = new ReversalRecorder(transfers.store, transfers.store, store, store, store,
            store, store, new ReversalWindow(WINDOW));
    final ReversalPostingStep postingStep = new ReversalPostingStep(ledger, recorder, transfers.clock);
    final RequestReversalService requestService = new RequestReversalService(recorder, store, transfers.clock);
    final ApproveReversalService approveService = new ApproveReversalService(recorder, postingStep,
            transfers.clock);
    final RejectReversalService rejectService = new RejectReversalService(recorder, transfers.clock);
    final ReversalQueryService queryService = new ReversalQueryService(store, store,
            transfers.viewRecorder);
    final RecoverUnknownReversalsService recoveryService = new RecoverUnknownReversalsService(store,
            new ReversalRecoveryStep(store, postingStep, store, recorder, transfers.recoveryPolicy,
                    transfers.clock),
            transfers.actorContext, transfers.recoveryPolicy, transfers.clock);

    /** A POSTED transfer that a checker approved, so the reversal must avoid that checker too. */
    Transfer postedWithChecker() {
        Transfer pending = transfers.createService.create(transfers.command(APPROVED_AMOUNT));
        Transfer posted = transfers.approveService.approve(new TransferDecisionCommand(pending.id(), CHECKER));
        requireStatus(posted, TransferStatus.POSTED);
        return posted;
    }

    /** A POSTED transfer below the approval threshold: it has no checker. */
    Transfer postedWithoutChecker() {
        Transfer posted = transfers.createService.create(transfers.command(money(SMALL_AMOUNT), MAKER));
        requireStatus(posted, TransferStatus.POSTED);
        return posted;
    }

    TransferReversal request(TransferId transferId) {
        return requestService.request(command(transferId, TestTransfers.newKey()));
    }

    RequestReversalCommand command(TransferId transferId, IdempotencyKey key) {
        return new RequestReversalCommand(transferId, ReversalReason.DUPLICATE_TRANSFER, REVERSER, key);
    }

    ReversalDecisionCommand decision(TransferReversal reversal, UserId checker) {
        return new ReversalDecisionCommand(reversal.transferId(), reversal.id(), checker);
    }

    TransferReversal approve(TransferReversal reversal) {
        return approveService.approve(decision(reversal, REVERSAL_CHECKER));
    }

    TransferReversal stored(ReversalId reversalId) {
        return store.stored(reversalId);
    }

    Transfer storedTransfer(TransferId transferId) {
        return transfers.store.stored(transferId);
    }

    private static void requireStatus(Transfer transfer, TransferStatus expected) {
        if (transfer.status() != expected) {
            throw new IllegalStateException("Test setup expected " + expected + " but got " + transfer.status());
        }
    }
}
