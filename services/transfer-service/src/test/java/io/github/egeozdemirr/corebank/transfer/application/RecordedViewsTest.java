package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.MAKER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Which looks at transfers and reversals are recorded, and with what (ADR-0037). */
class RecordedViewsTest {

    private static final PageQuery FIRST_PAGE = new PageQuery(0, 20);
    private static final Viewer REVIEWER = new Viewer(new Requester(CHECKER, null, true), ViewReason.COMPLAINT);
    private static final Viewer TRANSFER_MAKER = customer(MAKER);
    private static final Viewer SOMEBODY_ELSE = customer(new UserId("maker-2"));

    private final ReversalServicesFixture reversals = new ReversalServicesFixture();
    private final TransferServicesFixture transfers = reversals.transfers;

    @Test
    void whatAReviewerLooksAt_isRecordedWithTheReasonAndTheIds() {
        Transfer transfer = reversals.postedWithoutChecker();
        TransferReversal reversal = reversals.request(transfer.id());

        transfers.queryService.getTransfer(transfer.id(), REVIEWER);
        reversals.queryService.getReversal(transfer.id(), reversal.id(), REVIEWER);

        assertThat(transfers.views).allSatisfy(view -> {
            assertThat(view.viewer()).isEqualTo(REVIEWER);
            assertThat(view.outcome()).isEqualTo(TransferView.Outcome.SHOWN);
            assertThat(view.viewedAt()).isEqualTo(transfers.clock.instant());
        });
        assertThat(transfers.views).extracting(TransferView::items).containsExactly(
                new ViewedItems(ViewedItems.Resource.TRANSFER, List.of(transfer.id()), List.of()),
                new ViewedItems(ViewedItems.Resource.REVERSAL, List.of(transfer.id()), List.of(reversal.id())));
    }

    @Test
    void aPageOfAQueue_isRecordedWithWhatIsOnIt_evenIfThatIsNothing() {
        Transfer transfer = reversals.postedWithoutChecker();
        TransferReversal rejected = reversals.request(transfer.id());
        reversals.rejectService.reject(new ReversalDecisionCommand(transfer.id(), rejected.id(), CHECKER));
        TransferReversal waiting = reversals.request(transfer.id());

        transfers.queryService.listTransfers(Optional.of(TransferStatus.PENDING_APPROVAL), FIRST_PAGE, REVIEWER);
        transfers.queryService.listTransfers(Optional.empty(), FIRST_PAGE, REVIEWER);
        reversals.queryService.listReversals(Optional.empty(), FIRST_PAGE, REVIEWER);

        assertThat(transfers.views).extracting(view -> view.items().transfers())
                .containsExactly(List.of(), List.of(transfer.id()), List.of(transfer.id()));
        assertThat(transfers.views.getLast().items().resource()).isEqualTo(ViewedItems.Resource.REVERSAL_LIST);
        assertThat(transfers.views.getLast().items().reversals())
                .containsExactlyInAnyOrder(rejected.id(), waiting.id());
    }

    @Test
    void whatCustomersSeeOfTheirOwnTransfers_isNotRecorded() {
        Transfer own = reversals.postedWithoutChecker();

        transfers.queryService.getTransfer(own.id(), TRANSFER_MAKER);
        transfers.queryService.listTransfers(Optional.empty(), FIRST_PAGE, TRANSFER_MAKER);
        reversals.queryService.listReversals(Optional.empty(), FIRST_PAGE, TRANSFER_MAKER);

        assertThat(transfers.views).isEmpty();
    }

    /** The gateway cannot tell these from a wrong id (ADR-0036). A reversal is hidden from the transfer's maker too. */
    @Test
    void whatExistsAndIsNotTheirsToSee_isRecordedAsRefused_andAnUnknownIdIsNot() {
        Transfer transfer = reversals.postedWithoutChecker();
        TransferReversal reversal = reversals.request(transfer.id());

        assertThatThrownBy(() -> transfers.queryService.getTransfer(transfer.id(), SOMEBODY_ELSE))
                .isInstanceOf(TransferNotFoundException.class);
        assertThatThrownBy(() -> reversals.queryService.getReversal(transfer.id(), reversal.id(), TRANSFER_MAKER))
                .isInstanceOf(ReversalNotFoundException.class);
        assertThatThrownBy(() -> transfers.queryService.getTransfer(TransferId.newId(), SOMEBODY_ELSE))
                .isInstanceOf(TransferNotFoundException.class);
        assertThatThrownBy(() -> reversals.queryService.getReversal(transfer.id(), ReversalId.newId(),
                TRANSFER_MAKER)).isInstanceOf(ReversalNotFoundException.class);

        assertThat(transfers.views).hasSize(2)
                .extracting(TransferView::outcome).containsOnly(TransferView.Outcome.REFUSED);
        assertThat(transfers.views).extracting(TransferView::viewer).containsExactly(SOMEBODY_ELSE, TRANSFER_MAKER);
        assertThat(transfers.views.getLast().items()).isEqualTo(ViewedItems.of(reversal));
    }

    /** No record, no answer (ADR-0037). */
    @Test
    void aViewThatCannotBeRecorded_isNotShown() {
        Transfer transfer = reversals.postedWithoutChecker();
        ViewRecorder withoutOutbox = new ViewRecorder(view -> {
            throw new IllegalStateException("no outbox");
        }, transfers.clock);
        TransferQueryService transferQueries =
                new TransferQueryService(transfers.store, transfers.store, withoutOutbox);
        ReversalQueryService reversalQueries =
                new ReversalQueryService(reversals.store, reversals.store, withoutOutbox);

        assertThatThrownBy(() -> transferQueries.getTransfer(transfer.id(), REVIEWER))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> transferQueries.listTransfers(Optional.empty(), FIRST_PAGE, REVIEWER))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reversalQueries.listReversals(Optional.empty(), FIRST_PAGE, REVIEWER))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aViewer_givesAReasonExactlyIfTheySeeOtherPeoplesTransfers() {
        assertThatThrownBy(() -> new Viewer(REVIEWER.requester(), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Viewer(TRANSFER_MAKER.requester(), ViewReason.COMPLAINT))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Viewer customer(UserId user) {
        return new Viewer(new Requester(user, TestTransfers.CUSTOMER, false), null);
    }
}
