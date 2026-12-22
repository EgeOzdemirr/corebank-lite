package io.github.egeozdemirr.corebank.generator.domain;

import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.AccountOpening;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * The synthetic bank that scenarios act on: it opens accounts and posts transfers as P1 would, with the same envelope
 * and keys, and records each as an event and each pattern as a label.
 */
public final class Bank {

    private final BankSettings settings;
    private final Randomness randomness;
    private final HolderNames names;
    private final List<UserId> staff;
    private final List<SyntheticEvent> events = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private long lastAccountNumber;

    public Bank(BankSettings settings, Randomness randomness, HolderNames names) {
        this.settings = settings;
        this.randomness = randomness;
        this.names = names;
        this.staff = IntStream.range(0, settings.staff()).mapToObj(index -> userId()).toList();
    }

    /** Opens an account for a new customer at the given time. */
    public SyntheticAccount openAccount(Instant openedAt) {
        AccountId accountId = new AccountId(randomness.uuid());
        return open(accountId, new CustomerId(randomness.uuid()), userId(), names.next(), openedAt);
    }

    /** Opens an account for a new customer under the given name. */
    public SyntheticAccount openAccount(Instant openedAt, String holderName) {
        return open(new AccountId(randomness.uuid()), new CustomerId(randomness.uuid()), userId(), holderName,
                openedAt);
    }

    /** The event that opened the account. */
    public AccountOpening openingOf(SyntheticAccount account) {
        return events.stream()
                .filter(AccountOpening.class::isInstance)
                .map(AccountOpening.class::cast)
                .filter(opening -> opening.account().equals(account))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("the account was not opened at this bank"));
    }

    /** Opens another account for the customer who holds the given one, under the same holder and name. */
    public SyntheticAccount openAnotherAccount(SyntheticAccount customersAccount, Instant openedAt) {
        return open(new AccountId(randomness.uuid()), customersAccount.customerId(), customersAccount.holder(),
                customersAccount.holderName(), openedAt);
    }

    /** Posts a transfer the source's holder made; above the approval threshold a member of staff approved it. */
    public TransferPosting transfer(SyntheticAccount source, SyntheticAccount target, BigDecimal amount,
                                    Instant occurredAt) {
        Money money = new Money(amount, settings.currency());
        Optional<UserId> checker = money.isGreaterThan(settings.approvalThreshold())
                ? Optional.of(randomness.pick(staff)) : Optional.empty();
        TransferPosting posting = new TransferPosting(new EventId(randomness.uuid()),
                new CorrelationId(randomness.uuid()), new TransferId(randomness.uuid()), occurredAt, source, target,
                money, randomness.pick(Arrays.asList(Channel.values())), source.holder(), checker);
        events.add(posting);
        return posting;
    }

    /** Labels the events, transfers and openings, that form a pattern of the subject account. */
    public void label(SuspiciousPattern pattern, Expectation expectation, SyntheticAccount subject,
                      List<? extends SyntheticEvent> postings) {
        List<SyntheticEvent> inOrder = postings.stream().map(SyntheticEvent.class::cast)
                .sorted((first, second) -> first.occurredAt().compareTo(second.occurredAt())).toList();
        labels.add(new Label(randomness.uuid(), pattern, expectation, subject.accountId(),
                inOrder.stream().map(SyntheticEvent::eventId).toList(), inOrder.getFirst().occurredAt(),
                inOrder.getLast().occurredAt()));
    }

    private SyntheticAccount open(AccountId accountId, CustomerId customerId, UserId holder, String holderName,
                                  Instant openedAt) {
        lastAccountNumber++;
        SyntheticAccount account = new SyntheticAccount(accountId, customerId, holder,
                Iban.of(settings.bankCode(), lastAccountNumber), holderName, settings.currency(), openedAt);
        events.add(new AccountOpening(new EventId(randomness.uuid()), new CorrelationId(randomness.uuid()),
                randomness.pick(staff), account));
        return account;
    }

    public BigDecimal approvalThreshold() {
        return settings.approvalThreshold();
    }

    /** The events in the order the scenarios produced them; see {@link PublicationOrder} for the order they leave. */
    public List<SyntheticEvent> events() {
        return List.copyOf(events);
    }

    public List<Label> labels() {
        return List.copyOf(labels);
    }

    private UserId userId() {
        return new UserId(randomness.uuid().toString());
    }
}
