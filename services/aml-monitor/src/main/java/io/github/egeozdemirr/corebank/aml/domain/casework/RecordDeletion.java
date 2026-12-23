package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import java.time.Instant;
import java.util.Objects;

/** That a record was deleted, with the decision that started its retention period: what is left of it for good. */
public record RecordDeletion(DecidedRecord deleted, AccountId account, Instant decidedAt, Instant deletedAt) {

    public RecordDeletion {
        Objects.requireNonNull(deleted, "deleted");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(decidedAt, "decidedAt");
        Objects.requireNonNull(deletedAt, "deletedAt");
        if (deletedAt.isBefore(decidedAt)) {
            throw new IllegalArgumentException("a record is deleted after its decision");
        }
    }
}
