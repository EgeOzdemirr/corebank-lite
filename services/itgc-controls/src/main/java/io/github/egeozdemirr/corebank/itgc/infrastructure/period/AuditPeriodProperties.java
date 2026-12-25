package io.github.egeozdemirr.corebank.itgc.infrastructure.period;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import java.time.LocalDate;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** The audit period as audit-period.yml writes it; the domain refuses an incomplete one while the service starts. */
@ConfigurationProperties("corebank.itgc.audit-period")
record AuditPeriodProperties(int version, LocalDate startsOn, ZoneId timeZone, String rationale) {

    AuditPeriod toDomain() {
        return new AuditPeriod(version, startsOn, timeZone, rationale);
    }
}
