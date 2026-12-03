package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.CHECKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.ISTANBUL;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NEXT_BUSINESS_DAY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.egeozdemirr.corebank.transfer.application.port.OverdueApprovalReader;
import io.github.egeozdemirr.corebank.transfer.application.port.OverdueApprovalReader.OverdueApproval;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.FailureReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferFailed;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.support.InMemoryTransfers;
import io.github.egeozdemirr.corebank.transfer.support.RecordingActorContext.Run;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The daily sweep that expires approvals nobody decided on (ADR-0008). */
class ExpireOverdueApprovalsServiceTest {

    private static final int BATCH_SIZE = 100;

    private final TransferServicesFixture fixture = new TransferServicesFixture();

    @Test
    void overdueApproval_isExpiredAndItsLimitGivenBack() {
        Transfer pending = fixture.createService.create(fixture.command("60000.00"));
        fixture.clock.setInstant(NEXT_BUSINESS_DAY);

        assertThat(fixture.expiryService.expireOverdueApprovals(BATCH_SIZE)).isEqualTo(1);

        Transfer stored = fixture.store.stored(pending.id());
        assertThat(stored.status()).isEqualTo(TransferStatus.FAILED);
        assertThat(stored.snapshot().failureReason()).isEqualTo(FailureReason.APPROVAL_EXPIRED);
        assertThat(stored.snapshot().checker()).isNull();
        assertThat(fixture.usedToday()).isEqualTo(Money.zero(TestTransfers.TRY));
        assertThat(fixture.store.publishedEvents().getLast()).isInstanceOfSatisfying(TransferFailed.class,
                event -> assertThat(event.checker()).isEmpty());
    }

    /** The events of the expiry carry the system actor and the correlation id of the creating request. */
    @Test
    void expiry_runsAsTheSystemUnderTheRequestsCorrelationId() {
        Transfer pending = fixture.createService.create(fixture.command("60000.00"));
        fixture.clock.setInstant(NEXT_BUSINESS_DAY);

        fixture.expiryService.expireOverdueApprovals(BATCH_SIZE);

        assertThat(fixture.actorContext.runs()).containsExactly(
                new Run(SystemActor.APPROVAL_EXPIRY, InMemoryTransfers.correlationIdOf(pending.id())));
        assertThat(SystemActor.APPROVAL_EXPIRY.principal()).isEqualTo("system:approval-expiry");
    }

    @Test
    void approvalWithinItsBusinessDay_staysPending() {
        Transfer pending = fixture.createService.create(fixture.command("60000.00"));
        fixture.clock.setInstant(NEXT_BUSINESS_DAY.minusNanos(1_000));

        assertThat(fixture.expiryService.expireOverdueApprovals(BATCH_SIZE)).isZero();

        assertThat(fixture.store.stored(pending.id()).status()).isEqualTo(TransferStatus.PENDING_APPROVAL);
        assertThat(fixture.usedToday()).isEqualTo(money("60000.00"));
    }

    @Test
    void decidedAndAutomaticTransfers_areLeftAlone() {
        Transfer approved = fixture.createService.create(fixture.command("60000.00"));
        fixture.approveService.approve(new TransferDecisionCommand(approved.id(), CHECKER));
        Transfer automatic = fixture.createService.create(fixture.command("100.00"));
        fixture.clock.setInstant(NEXT_BUSINESS_DAY);

        assertThat(fixture.expiryService.expireOverdueApprovals(BATCH_SIZE)).isZero();

        assertThat(fixture.store.stored(approved.id()).status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.store.stored(automatic.id()).status()).isEqualTo(TransferStatus.POSTED);
    }

    @Test
    void moreOverdueApprovalsThanOneBatch_areAllExpired() {
        List<Transfer> pending = List.of(fixture.createService.create(fixture.command("60000.00")),
                fixture.createService.create(fixture.command("60000.00")),
                fixture.createService.create(fixture.command("60000.00")));
        fixture.clock.setInstant(NEXT_BUSINESS_DAY);

        assertThat(fixture.expiryService.expireOverdueApprovals(2)).isEqualTo(3);

        assertThat(pending).allSatisfy(transfer ->
                assertThat(fixture.store.stored(transfer.id()).status()).isEqualTo(TransferStatus.FAILED));
    }

    /** A checker who decided after the candidate was read wins; the sweep changes nothing then. */
    @Test
    void transferDecidedAfterItWasRead_isNotExpired() {
        Transfer pending = fixture.createService.create(fixture.command("60000.00"));
        fixture.approveService.approve(new TransferDecisionCommand(pending.id(), CHECKER));
        fixture.clock.setInstant(NEXT_BUSINESS_DAY);
        int eventsBefore = fixture.store.publishedEvents().size();

        assertThat(fixture.recorder.expireIfOverdue(pending.id(), NEXT_BUSINESS_DAY)).isFalse();

        assertThat(fixture.store.stored(pending.id()).status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.store.publishedEvents()).hasSize(eventsBefore);
    }

    /** If the stored day and the calendar ever disagree, a full batch that expires nothing must not loop forever. */
    @Test
    void fullBatchThatExpiresNothing_endsTheSweep() {
        Transfer pending = fixture.createService.create(fixture.command("60000.00"));
        OverdueApprovalReader disagreeingReader =
                (today, limit) -> List.of(new OverdueApproval(pending.id(), "trace-disagreeing"));
        ExpireOverdueApprovalsService service = new ExpireOverdueApprovalsService(disagreeingReader,
                fixture.recorder, fixture.actorContext, ISTANBUL, fixture.clock);

        int expired = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> service.expireOverdueApprovals(1));

        assertThat(expired).isZero();
        assertThat(fixture.store.stored(pending.id()).status()).isEqualTo(TransferStatus.PENDING_APPROVAL);
    }

    @Test
    void batchSizeBelowOne_isRefused() {
        assertThatThrownBy(() -> fixture.expiryService.expireOverdueApprovals(0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
