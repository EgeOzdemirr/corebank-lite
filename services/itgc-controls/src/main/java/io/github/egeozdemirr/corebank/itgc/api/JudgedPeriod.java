package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import java.time.Instant;
import java.time.LocalDate;

/** The audit period a run judged, by the version on record. */
record JudgedPeriod(int version, LocalDate startsOn, Instant startsAt, String rationale) {

    /** {@code null} for a run from before there were periods. */
    static JudgedPeriod from(AuditPeriod period) {
        return period == null ? null
                : new JudgedPeriod(period.version(), period.startsOn(), period.startsAt(), period.rationale());
    }
}
