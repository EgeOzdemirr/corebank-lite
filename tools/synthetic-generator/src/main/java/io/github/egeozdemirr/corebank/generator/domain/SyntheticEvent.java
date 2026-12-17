package io.github.egeozdemirr.corebank.generator.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/** A business fact of the synthetic bank, published as one event of the contracts. */
public sealed interface SyntheticEvent {

    EventId eventId();

    CorrelationId correlationId();

    Instant occurredAt();

    UserId actor();

    /** The partition key: the account whose events must stay in order (handover, "Partition keys"). */
    AccountId partitionKey();

    /** An account was opened; published as {@code AccountOpened}. */
    record AccountOpening(EventId eventId, CorrelationId correlationId, UserId actor, SyntheticAccount account)
            implements SyntheticEvent {

        public AccountOpening {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(correlationId, "correlationId");
            Objects.requireNonNull(actor, "actor");
            Objects.requireNonNull(account, "account");
        }

        @Override
        public Instant occurredAt() {
            return account.openedAt();
        }

        @Override
        public AccountId partitionKey() {
            return account.accountId();
        }
    }

    /**
     * A transfer was posted; published as {@code TransferPosted}. A transfer above the approval threshold names the
     * checker who approved it, and the posting is then the checker's act.
     */
    record TransferPosting(EventId eventId, CorrelationId correlationId, TransferId transferId, Instant occurredAt,
                           SyntheticAccount source, SyntheticAccount target, Money amount, Channel channel,
                           UserId maker, Optional<UserId> checker) implements SyntheticEvent {

        public TransferPosting {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(correlationId, "correlationId");
            Objects.requireNonNull(transferId, "transferId");
            Objects.requireNonNull(occurredAt, "occurredAt");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(amount, "amount");
            Objects.requireNonNull(channel, "channel");
            Objects.requireNonNull(maker, "maker");
            Objects.requireNonNull(checker, "checker");
            if (source.accountId().equals(target.accountId())) {
                throw new IllegalArgumentException("A transfer moves money between two accounts");
            }
            if (checker.filter(maker::equals).isPresent()) {
                throw new IllegalArgumentException("The checker is never the maker");
            }
        }

        @Override
        public UserId actor() {
            return checker.orElse(maker);
        }

        @Override
        public AccountId partitionKey() {
            return source.accountId();
        }
    }
}
