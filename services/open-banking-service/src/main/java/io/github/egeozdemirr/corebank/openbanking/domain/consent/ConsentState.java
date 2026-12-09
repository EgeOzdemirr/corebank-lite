package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import java.time.Instant;
import java.util.Objects;

/**
 * Where a stored consent stands.
 *
 * @param status    its status
 * @param changedAt when it got that status
 * @param version   the stored version it was read at; the store refuses an update based on an older one
 */
public record ConsentState(ConsentStatus status, Instant changedAt, long version) {

    public ConsentState {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(changedAt, "changedAt");
    }
}
