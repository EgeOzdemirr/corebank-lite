package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * What a run gives its verdict on: everything since the start of the period. An event from before it is reported apart
 * and changes neither the verdict nor its numbers; what exists now, such as an account with its roles, always belongs
 * to the period, however old it is.
 *
 * @param rationale why the period starts on that day
 */
public record AuditPeriod(int version, LocalDate startsOn, ZoneId zone, String rationale) {

    public AuditPeriod {
        Objects.requireNonNull(startsOn, "startsOn");
        Objects.requireNonNull(zone, "zone");
        if (version <= 0 || rationale == null || rationale.isBlank()) {
            throw new IllegalArgumentException("the audit period needs a version and a rationale");
        }
    }

    public Instant startsAt() {
        return startsOn.atStartOfDay(zone).toInstant();
    }
}
