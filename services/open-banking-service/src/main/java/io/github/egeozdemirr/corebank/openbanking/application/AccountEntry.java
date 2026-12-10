package io.github.egeozdemirr.corebank.openbanking.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One ledger line of an account: ids, kind, direction, amount and time. The other account of the posting is not
 * shown, so a read shows nothing of anyone else. The posting type is account-service's name for it, passed on as it
 * is, so a new type there needs no change here.
 */
public record AccountEntry(UUID entryId, UUID postingId, String postingType, EntryDirection direction, Amount amount,
                           Instant postedAt) {

    public AccountEntry {
        Objects.requireNonNull(entryId, "entryId");
        Objects.requireNonNull(postingId, "postingId");
        Objects.requireNonNull(postingType, "postingType");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(postedAt, "postedAt");
    }
}
