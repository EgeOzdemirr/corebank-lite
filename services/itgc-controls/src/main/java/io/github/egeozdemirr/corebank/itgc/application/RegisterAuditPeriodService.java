package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriodConflictException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Puts the configured audit period in force at start-up. Every run names the version it judged by, so a registered one
 * never changes: moving its start without a new version stops the start (ADR-0033).
 */
@Service
public class RegisterAuditPeriodService {

    private final AuditPeriodVersions versions;
    private final Clock clock;

    public RegisterAuditPeriodService(AuditPeriodVersions versions, Clock clock) {
        this.versions = versions;
        this.clock = clock;
    }

    @Transactional
    public AuditPeriod register(AuditPeriod configured) {
        Instant now = clock.instant();
        if (configured.startsAt().isAfter(now)) {
            // Everything that has ever happened would be before it, and no control would have anything to judge.
            throw new IllegalArgumentException("the audit period v" + configured.version() + " has not started yet");
        }
        versions.addIfAbsent(configured, now);
        return versions.find(configured.version()).filter(configured::equals)
                .orElseThrow(() -> new AuditPeriodConflictException(configured.version()));
    }
}
