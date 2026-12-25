package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import java.time.Instant;
import java.util.Optional;

/** Every version of the audit period the service has run with; append-only. */
public interface AuditPeriodVersions {

    void addIfAbsent(AuditPeriod period, Instant registeredAt);

    Optional<AuditPeriod> find(int version);
}
