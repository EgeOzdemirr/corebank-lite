package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.NoteSubject;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import io.github.egeozdemirr.corebank.aml.support.YamlSettings;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PartyNameRefusalMetricsTest {

    private static final ActorId ANALYST = new ActorId("aml-analyst-1");
    private static final ActorId COLLEAGUE = new ActorId("aml-analyst-2");

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-24T09:00:00Z"));
    private final PartyNameRefusalMetrics metrics = new PartyNameRefusalMetrics(YamlSettings.bind("application.yml",
            "corebank.aml.party-name-refusals", PartyNameRefusalProperties.class), clock, meters);

    @Test
    void theMostOfOnePerson_withinTheHour_isShown_andTheTotalApart() {
        assertThat(mostByOnePerson()).isZero();
        assertThat(total()).isZero();
        refuse(ANALYST);
        clock.advance(Duration.ofMinutes(40));
        refuse(ANALYST);
        refuse(COLLEAGUE);
        assertThat(mostByOnePerson()).isEqualTo(2);
        refuse(ANALYST);
        assertThat(mostByOnePerson()).isEqualTo(3).isEqualTo(gauge(PartyNameRefusalMetrics.ALERT_FROM));

        clock.advance(Duration.ofMinutes(21));
        assertThat(mostByOnePerson()).as("the first is older than an hour").isEqualTo(2);
        clock.advance(Duration.ofHours(1));
        assertThat(mostByOnePerson()).isZero();
        assertThat(total()).isEqualTo(4);
    }

    @Test
    void settingsThatWouldNeverOrAlwaysFire_areRefused() {
        assertThatThrownBy(() -> new PartyNameRefusalProperties(Duration.ZERO, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PartyNameRefusalProperties(null, 3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PartyNameRefusalProperties(Duration.ofHours(1), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void refuse(ActorId writer) {
        metrics.noticed(new PartyNameRefusal(new NoteSubject.OfCase(new CaseId(UUID.randomUUID()),
                new AccountId(UUID.randomUUID())), writer, clock.instant()));
    }

    private long total() {
        return Math.round(meters.get(PartyNameRefusalMetrics.REFUSALS_METER).counter().count());
    }

    private int mostByOnePerson() {
        return gauge(PartyNameRefusalMetrics.MOST_BY_ONE_PERSON);
    }

    private int gauge(String name) {
        return (int) Math.round(meters.get(name).gauge().value());
    }
}
