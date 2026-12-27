package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.application.ReversalServicesFixture.REVERSAL_CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.MAKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.money;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The lists behind the panel's queues: newest first, a reviewer sees every transfer and reversal, anyone else only
 * the transfers they made and no reversal (ADR-0012, ADR-0016).
 */
class ListingServicesTest {

    private static final UserId OTHER_MAKER = new UserId("maker-2");
    private static final Viewer REVIEWER = new Viewer(new Requester(REVERSAL_CHECKER, null, true),
            ViewReason.TRANSACTION_REVIEW);
    private static final Viewer MAKER_ONLY = new Viewer(new Requester(MAKER, TestTransfers.CUSTOMER, false), null);
    private static final PageQuery FIRST_PAGE = new PageQuery(0, 20);

    private final ReversalServicesFixture fixture = new ReversalServicesFixture();
    private final TransferServicesFixture transfers = fixture.transfers;

    @Test
    void reviewer_listsEveryTransferNewestFirst() {
        Transfer first = madeBy(MAKER, "10.00");
        Transfer second = madeBy(OTHER_MAKER, "20.00");
        Transfer third = madeBy(MAKER, ReversalServicesFixture.APPROVED_AMOUNT);

        PageResult<Transfer> listed = transfers.queryService.listTransfers(Optional.empty(), FIRST_PAGE, REVIEWER);

        assertThat(listed.items()).extracting(Transfer::id).containsExactly(third.id(), second.id(), first.id());
        assertThat(listed.totalItems()).isEqualTo(3);
    }

    @Test
    void statusFilter_isTheApprovalQueue() {
        madeBy(MAKER, "10.00");
        Transfer pending = madeBy(OTHER_MAKER, ReversalServicesFixture.APPROVED_AMOUNT);

        assertThat(transfers.queryService.listTransfers(Optional.of(TransferStatus.PENDING_APPROVAL), FIRST_PAGE,
                REVIEWER).items()).extracting(Transfer::id).containsExactly(pending.id());
    }

    @Test
    void anyoneElse_listsOnlyTheTransfersTheyMade() {
        Transfer own = madeBy(MAKER, "10.00");
        madeBy(OTHER_MAKER, "20.00");
        Transfer ownPending = madeBy(MAKER, ReversalServicesFixture.APPROVED_AMOUNT);

        assertThat(transfers.queryService.listTransfers(Optional.empty(), FIRST_PAGE, MAKER_ONLY).items())
                .extracting(Transfer::id).containsExactly(ownPending.id(), own.id());
        assertThat(transfers.queryService.listTransfers(Optional.of(TransferStatus.POSTED), FIRST_PAGE, MAKER_ONLY)
                .items()).extracting(Transfer::id).containsExactly(own.id());
    }

    @Test
    void page_holdsItsShareAndTheTotal() {
        Transfer oldest = madeBy(MAKER, "10.00");
        madeBy(MAKER, "20.00");
        madeBy(MAKER, "30.00");

        PageResult<Transfer> secondPage = transfers.queryService.listTransfers(Optional.empty(), new PageQuery(1, 2),
                REVIEWER);

        assertThat(secondPage.items()).extracting(Transfer::id).containsExactly(oldest.id());
        assertThat(secondPage).extracting(PageResult::page, PageResult::size, PageResult::totalItems)
                .containsExactly(1, 2, 3L);
    }

    @Test
    void reviewer_listsReversalsNewestFirstAndByStatus() {
        TransferReversal decided = fixture.approve(fixture.request(fixture.postedWithoutChecker().id()));
        later();
        TransferReversal waiting = fixture.request(fixture.postedWithoutChecker().id());

        assertThat(fixture.queryService.listReversals(Optional.empty(), FIRST_PAGE, REVIEWER).items())
                .extracting(TransferReversal::id).containsExactly(waiting.id(), decided.id());
        assertThat(fixture.queryService.listReversals(Optional.of(ReversalStatus.PENDING_APPROVAL), FIRST_PAGE,
                REVIEWER).items()).extracting(TransferReversal::id).containsExactly(waiting.id());
    }

    /** The reason code may say fraud; a customer must never see it (ADR-0016). */
    @Test
    void anyoneElse_seesNoReversal() {
        fixture.request(fixture.postedWithoutChecker().id());

        PageResult<TransferReversal> listed = fixture.queryService.listReversals(Optional.empty(), FIRST_PAGE,
                MAKER_ONLY);

        assertThat(listed.items()).isEmpty();
        assertThat(listed.totalItems()).isZero();
    }

    private Transfer madeBy(UserId maker, String amount) {
        later();
        return transfers.createService.create(transfers.command(money(amount), maker));
    }

    /** Each new item a minute after the previous one, so the order is by time and not by chance. */
    private void later() {
        transfers.clock.setInstant(transfers.clock.instant().plus(Duration.ofMinutes(1)));
    }
}
