package io.github.egeozdemirr.corebank.itgc.infrastructure.period;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.support.YamlSettings;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The period the owner decided on (ADR-0033): another start is another decision and has to change this test, too. */
class AuditPeriodFileTest {

    private static final Instant SONARCLOUD_CAME_TO_MAIN = Instant.parse("2026-12-08T20:12:04Z");

    @Test
    void theFirstPeriodStartsOnTheFirstFullDayOfEveryCheck() {
        AuditPeriod period = YamlSettings.bind("audit-period.yml", "corebank.itgc.audit-period",
                AuditPeriodProperties.class).toDomain();

        assertThat(period.version()).isEqualTo(1);
        assertThat(period.startsOn()).isEqualTo(LocalDate.parse("2026-12-09"));
        assertThat(period.startsAt()).isAfter(SONARCLOUD_CAME_TO_MAIN);
        assertThat(period.rationale()).contains("not from its result", "pull request 56");
    }
}
