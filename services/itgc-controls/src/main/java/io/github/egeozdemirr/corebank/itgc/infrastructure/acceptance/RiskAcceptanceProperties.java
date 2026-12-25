package io.github.egeozdemirr.corebank.itgc.infrastructure.acceptance;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.AcceptancePeriod;
import io.github.egeozdemirr.corebank.itgc.domain.acceptance.CompensatingControl;
import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptance;
import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The accepted risks as risk-acceptances.yml writes them; the domain refuses an incomplete one at startup.
 *
 * @param qualityGateCheck the check whose success stands for SONARCLOUD_QUALITY_GATE
 */
@ConfigurationProperties("corebank.itgc.risk-acceptances")
record RiskAcceptanceProperties(int version, String qualityGateCheck, List<Entry> entries) {

    RiskAcceptanceProperties {
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    RiskAcceptances toRegister() {
        return new RiskAcceptances(version, entries.stream().map(Entry::toDomain).toList());
    }

    record Entry(String id, String control, String finding, String scope, String owner, String rationale,
                 Set<CompensatingControl> compensatingControls, LocalDate acceptedOn, LocalDate validUntil,
                 LocalDate nextReview) {

        Entry {
            compensatingControls = compensatingControls == null ? Set.of() : Set.copyOf(compensatingControls);
        }

        RiskAcceptance toDomain() {
            return new RiskAcceptance(id, new ControlId(control), finding, scope, owner, rationale,
                    compensatingControls, new AcceptancePeriod(acceptedOn, validUntil, nextReview));
        }
    }
}
