package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import java.time.Duration;
import java.time.Instant;

/** How many days a whitelist entry applies once it is approved. */
public record WhitelistValidity(int days) {

    public WhitelistValidity {
        if (days <= 0) {
            throw new IllegalArgumentException("A whitelist entry applies for at least one day");
        }
    }

    Instant endFrom(Instant approvedAt) {
        return approvedAt.plus(Duration.ofDays(days));
    }
}
