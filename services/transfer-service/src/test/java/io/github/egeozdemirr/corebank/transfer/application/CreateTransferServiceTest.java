package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.MAKER;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.TRY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.USD;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountReference;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.exception.AccountNotActiveException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.AccountNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ChannelNotAllowedException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.CustomerIdentityRequiredException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.DailyLimitExceededException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.SingleTransactionLimitExceededException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.SourceAccountNotOwnedException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.UnsupportedCurrencyException;
import io.github.egeozdemirr.corebank.transfer.domain.identity.Iban;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.FailureReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferApproved;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferFailed;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferPosted;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferRequested;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.support.ScriptedPostingGateway;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import org.junit.jupiter.api.Test;

class CreateTransferServiceTest {

    private final TransferServicesFixture fixture = new TransferServicesFixture();

    @Test
    void transferUpToTheThreshold_isApprovedAndPostedAtOnce() {
        Transfer transfer = fixture.createService.create(fixture.command("50000.00"));

        assertThat(transfer.status()).isEqualTo(TransferStatus.POSTED);
        assertThat(transfer.snapshot().timeline().postedAt()).contains(ScriptedPostingGateway.POSTED_AT);
        assertThat(fixture.store.stored(transfer.id()).status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.store.publishedEvents()).hasExactlyElementsOfTypes(TransferRequested.class,
                TransferApproved.class, TransferPosted.class);
        assertThat(fixture.usedToday()).isEqualTo(money("50000.00"));
    }

    @Test
    void transferAboveTheThreshold_waitsForApprovalAndIsNotPosted() {
        Transfer transfer = fixture.createService.create(fixture.command("50000.01"));

        assertThat(transfer.status()).isEqualTo(TransferStatus.PENDING_APPROVAL);
        assertThat(fixture.ledger.calls()).isEmpty();
        assertThat(fixture.usedToday()).isEqualTo(money("50000.01"));
    }

    @Test
    void definiteRejection_failsTheTransferAndGivesTheLimitBack() {
        fixture.ledger.willAnswer(new PostingOutcome.Rejected(new FailureReason("INSUFFICIENT_FUNDS")));

        Transfer transfer = fixture.createService.create(fixture.command("100.00"));

        assertThat(transfer.status()).isEqualTo(TransferStatus.FAILED);
        assertThat(transfer.snapshot().failureReason()).isEqualTo(new FailureReason("INSUFFICIENT_FUNDS"));
        assertThat(fixture.store.publishedEvents().getLast()).isInstanceOf(TransferFailed.class);
        assertThat(fixture.usedToday()).isEqualTo(money("0.00"));
    }

    @Test
    void unknownOutcome_leavesTheTransferApprovedWithItsLimitReserved() {
        fixture.ledger.willAnswer(new PostingOutcome.Unknown("DEADLINE_EXCEEDED"));

        Transfer transfer = fixture.createService.create(fixture.command("100.00"));

        assertThat(transfer.status()).isEqualTo(TransferStatus.APPROVED);
        assertThat(fixture.store.stored(transfer.id()).status()).isEqualTo(TransferStatus.APPROVED);
        assertThat(fixture.usedToday()).isEqualTo(money("100.00"));
        assertThat(fixture.store.publishedEvents()).noneMatch(TransferFailed.class::isInstance);
        assertThat(fixture.store.isFlaggedForReview(transfer.id())).isFalse();
    }

    @Test
    void postingIdConflict_staysApprovedAndIsFlaggedForReview() {
        fixture.ledger.willAnswer(new PostingOutcome.IdConflict());

        Transfer transfer = fixture.createService.create(fixture.command("100.00"));

        assertThat(transfer.status()).isEqualTo(TransferStatus.APPROVED);
        assertThat(fixture.store.isFlaggedForReview(transfer.id())).isTrue();
        assertThat(fixture.ledger.calls()).hasSize(1);
    }

    /** The second line of defence (ADR-0006): even without the idempotency store, a key creates one transfer. */
    @Test
    void secondRequestWithTheSameKey_isRefusedAndPointsToTheFirstTransfer() {
        IdempotencyKey key = TestTransfers.newKey();
        Transfer first = fixture.createService.create(fixture.command(money("100.00"), MAKER, key));

        assertThatThrownBy(() -> fixture.createService.create(fixture.command(money("100.00"), MAKER, key)))
                .isInstanceOfSatisfying(IdempotencyKeyAlreadyUsedException.class,
                        refused -> assertThat(refused.existingTransfer()).isEqualTo(first.id()));
        assertThat(fixture.store.storedCount()).isOne();
        assertThat(fixture.ledger.calls()).containsExactly(first.id());
        // The reservation is rolled back together with the refused insert; the in-memory fakes have no
        // transactions, so IdempotencyDatabaseGuardIT checks the daily usage against the real database.
    }

    @Test
    void sameKeyFromAnotherMaker_isAnotherRequest() {
        IdempotencyKey key = TestTransfers.newKey();
        fixture.createService.create(fixture.command(money("100.00"), MAKER, key));

        Transfer other = fixture.createService.create(fixture.command(money("100.00"), TestTransfers.CHECKER, key));

        assertThat(other.status()).isEqualTo(TransferStatus.POSTED);
        assertThat(fixture.store.storedCount()).isEqualTo(2);
    }

    @Test
    void dailyLimit_isCheckedBeforeAnythingIsRecorded() {
        fixture.createService.create(fixture.command("100000.00"));
        fixture.createService.create(fixture.command("100000.00"));

        assertThatThrownBy(() -> fixture.createService.create(fixture.command("50000.01")))
                .isInstanceOf(DailyLimitExceededException.class);
        assertThat(fixture.store.storedCount()).isEqualTo(2);
        assertThat(fixture.usedToday()).isEqualTo(money("200000.00"));
        assertThat(fixture.createService.create(fixture.command("50000.00")).status())
                .isEqualTo(TransferStatus.POSTED);
    }

    /** Local checks come first, so an invalid request never waits for account-service. */
    @Test
    void localRejections_neverReachAccountService() {
        assertThatThrownBy(() -> fixture.createService.create(fixture.command("100000.01")))
                .isInstanceOf(SingleTransactionLimitExceededException.class);
        assertThatThrownBy(() -> fixture.createService.create(fixture.command(Money.of("1.00", USD), MAKER)))
                .isInstanceOf(UnsupportedCurrencyException.class);
        assertThat(fixture.accounts.lookups()).isZero();
        assertThat(fixture.store.storedCount()).isZero();
    }

    @Test
    void closedOrUnknownAccounts_areRejectedBeforeAnythingIsRecorded() {
        TransferServicesFixture closedTarget = new TransferServicesFixture();
        closedTarget.accounts.add(TestTransfers.account("TR269999900000000000000003", TRY), false);
        CreateTransferCommand toClosed = new CreateTransferCommand(closedTarget.source.accountId(),
                new Iban("TR269999900000000000000003"),
                new BeneficiaryName("Ayşe Yılmaz"),
                money("1.00"), TransferChannel.API, MAKER, TestTransfers.CUSTOMER, TestTransfers.newKey());

        assertThatThrownBy(() -> closedTarget.createService.create(toClosed))
                .isInstanceOf(AccountNotActiveException.class);
        assertThat(closedTarget.store.storedCount()).isZero();

        TransferServicesFixture empty = new TransferServicesFixture();
        empty.accounts.makeUnavailable();
        assertThatThrownBy(() -> empty.createService.create(empty.command("1.00")))
                .isInstanceOf(AccountServiceUnavailableException.class);
    }

    @Test
    void unknownTargetIban_isNotFound() {
        CreateTransferCommand toUnknown = new CreateTransferCommand(fixture.source.accountId(),
                new Iban("TR269999900000000000000003"),
                new BeneficiaryName("Ayşe Yılmaz"),
                money("1.00"), TransferChannel.API, MAKER, TestTransfers.CUSTOMER, TestTransfers.newKey());

        assertThatThrownBy(() -> fixture.createService.create(toUnknown)).isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void customer_debitingSomeoneElsesAccount_isRefusedBeforeAnythingIsRecorded() {
        CustomerId otherCustomer = new CustomerId(TestTokens.OTHER_CUSTOMER);
        CreateTransferCommand fromForeignAccount = fixture.commandFrom(fixture.source, otherCustomer,
                money("10.00"), MAKER, TestTransfers.newKey());

        assertThatThrownBy(() -> fixture.createService.create(fromForeignAccount))
                .isInstanceOf(SourceAccountNotOwnedException.class)
                .hasMessageNotContaining(TestTransfers.SOURCE_IBAN);
        assertThat(fixture.accounts.lookups()).as("the target is not even looked up").isEqualTo(1);
        assertThat(fixture.store.storedCount()).isZero();
        assertThat(fixture.store.publishedEvents()).isEmpty();
        assertThat(fixture.usedToday()).isEqualTo(Money.zero(TRY));
    }

    /** Ownership is checked first, so a customer cannot learn that someone else's account is closed. */
    @Test
    void ownershipIsCheckedBeforeTheAccountsState() {
        AccountReference foreignClosed = TestTransfers.account("TR269999900000000000000003", TRY);
        fixture.accounts.add(foreignClosed, new CustomerId(TestTokens.OTHER_CUSTOMER), false);

        assertThatThrownBy(() -> fixture.createService.create(fixture.commandFrom(foreignClosed,
                TestTransfers.CUSTOMER, money("10.00"), MAKER, TestTransfers.newKey())))
                .isInstanceOf(SourceAccountNotOwnedException.class);
    }

    @Test
    void accountWithoutAKnownOwner_belongsToNobody() {
        AccountReference ownerUnknown = TestTransfers.account("TR269999900000000000000003", TRY);
        fixture.accounts.add(ownerUnknown, null, true);

        assertThatThrownBy(() -> fixture.createService.create(fixture.commandFrom(ownerUnknown,
                TestTransfers.CUSTOMER, money("10.00"), MAKER, TestTransfers.newKey())))
                .isInstanceOf(SourceAccountNotOwnedException.class);
        assertThat(fixture.store.storedCount()).isZero();
    }

    @Test
    void loginWithoutCustomerId_cannotCreateTransfers_andNothingIsLookedUp() {
        CreateTransferCommand fromStaff = fixture.commandFrom(fixture.source, null, money("10.00"), MAKER,
                TestTransfers.newKey());

        assertThatThrownBy(() -> fixture.createService.create(fromStaff))
                .isInstanceOf(CustomerIdentityRequiredException.class);
        assertThat(fixture.accounts.lookups()).isZero();
        assertThat(fixture.store.storedCount()).isZero();
    }

    /** Only a payment that open-banking-service relays may carry the OPEN_BANKING channel (ADR-0026). */
    @Test
    void openBankingChannel_isRefusedFromTheCustomerBeforeAnythingIsLookedUp() {
        CreateTransferCommand claimingOpenBanking = new CreateTransferCommand(fixture.source.accountId(),
                fixture.target.iban(), new BeneficiaryName(TestTransfers.BENEFICIARY_NAME), money("10.00"),
                TransferChannel.OPEN_BANKING, MAKER, TestTransfers.CUSTOMER, TestTransfers.newKey());

        assertThatThrownBy(() -> fixture.createService.create(claimingOpenBanking))
                .isInstanceOf(ChannelNotAllowedException.class);
        assertThat(fixture.accounts.lookups()).isZero();
        assertThat(fixture.store.storedCount()).isZero();
    }
}
