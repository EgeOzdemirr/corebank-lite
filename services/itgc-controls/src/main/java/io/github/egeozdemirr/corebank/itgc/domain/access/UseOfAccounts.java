package io.github.egeozdemirr.corebank.itgc.domain.access;

import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/** Whether the accounts were used lately, or why nobody can say. */
public sealed interface UseOfAccounts {

    /** The logins on record go back far enough: whoever is not in {@code usedAccounts} did not log in since then. */
    record Known(UnusedAfter unusedAfter, Instant since, Set<String> usedAccounts) implements UseOfAccounts {

        public Known {
            Objects.requireNonNull(unusedAfter, "unusedAfter");
            Objects.requireNonNull(since, "since");
            usedAccounts = Set.copyOf(usedAccounts);
        }
    }

    record Unknown(UnavailableReason reason) implements UseOfAccounts {

        public Unknown {
            Objects.requireNonNull(reason, "reason");
        }
    }
}
