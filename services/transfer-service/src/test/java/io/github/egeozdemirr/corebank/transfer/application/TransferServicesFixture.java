package io.github.egeozdemirr.corebank.transfer.application;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.ISTANBUL;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.NOW;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.POLICY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.SOURCE_IBAN;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.TARGET_IBAN;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.TRY;
import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.account;

import io.github.egeozdemirr.corebank.transfer.domain.account.AccountReference;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.support.FakeAccountDirectory;
import io.github.egeozdemirr.corebank.transfer.support.InMemoryTransfers;
import io.github.egeozdemirr.corebank.transfer.support.MutableClock;
import io.github.egeozdemirr.corebank.transfer.support.RecordingActorContext;
import io.github.egeozdemirr.corebank.transfer.support.ScriptedPostingGateway;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** The application services wired to in-memory fakes, with one source and one target account. */
final class TransferServicesFixture {

    static final Duration RECOVERY_GRACE = Duration.ofSeconds(30);

    final InMemoryTransfers store = new InMemoryTransfers();
    final FakeAccountDirectory accounts = new FakeAccountDirectory();
    final ScriptedPostingGateway ledger = new ScriptedPostingGateway();
    final MutableClock clock = new MutableClock(NOW);
    final RecordingActorContext actorContext = new RecordingActorContext();
    final AccountReference source = account(SOURCE_IBAN, TRY);
    final AccountReference target = account(TARGET_IBAN, TRY);

    final TransferRecorder recorder = new TransferRecorder(store, store, store, store, store, ISTANBUL);
    final TransferPostingStep postingStep = new TransferPostingStep(ledger, recorder, clock);

    final CreateTransferService createService =
            new CreateTransferService(accounts, store, POLICY, recorder, postingStep, clock);
    final ApproveTransferService approveService =
            new ApproveTransferService(recorder, postingStep, ISTANBUL, clock);
    final RejectTransferService rejectService = new RejectTransferService(recorder, ISTANBUL, clock);
    /** Who looked at what, as it would be published (ADR-0037). */
    final List<TransferView> views = new ArrayList<>();
    final ViewRecorder viewRecorder = new ViewRecorder(views::add, clock);
    final TransferQueryService queryService = new TransferQueryService(store, store, viewRecorder);
    final PostingRecoveryPolicy recoveryPolicy = new PostingRecoveryPolicy(RECOVERY_GRACE, 50, 3,
            new RecoveryBackoff(Duration.ofMinutes(1), 2, Duration.ofHours(1)));
    final RecoverUnknownPostingsService recoveryService = new RecoverUnknownPostingsService(store,
            new PostingRecoveryStep(store, postingStep, store, recorder, recoveryPolicy, clock), actorContext,
            recoveryPolicy, clock);
    final InitiatePaymentService paymentService = new InitiatePaymentService(createService, store, actorContext);
    final ExpireOverdueApprovalsService expiryService =
            new ExpireOverdueApprovalsService(store, recorder, actorContext, ISTANBUL, clock);

    TransferServicesFixture() {
        accounts.add(source, true);
        accounts.add(target, true);
    }

    CreateTransferCommand command(String amount) {
        return command(Money.of(amount, TRY), TestTransfers.MAKER);
    }

    CreateTransferCommand command(Money amount, UserId maker) {
        return command(amount, maker, TestTransfers.newKey());
    }

    CreateTransferCommand command(Money amount, UserId maker, IdempotencyKey idempotencyKey) {
        return commandFrom(source, TestTransfers.CUSTOMER, amount, maker, idempotencyKey);
    }

    /** As a login acting for {@code customer} (or for no customer) asking to debit {@code sourceAccount}. */
    CreateTransferCommand commandFrom(AccountReference sourceAccount, CustomerId customer, Money amount, UserId maker,
                                      IdempotencyKey idempotencyKey) {
        return new CreateTransferCommand(sourceAccount.accountId(), target.iban(), new BeneficiaryName("Mehmet Demir"),
                amount, TransferChannel.MOBILE, maker, customer, idempotencyKey);
    }

    Money usedToday() {
        return store.dailyTotal(source.accountId(), ISTANBUL.businessDayOf(NOW), Money.zero(TRY));
    }
}
