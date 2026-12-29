package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import io.github.egeozdemirr.corebank.aml.application.PartyNameRefusalWatch;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * How many notes were refused because they name a party: all of them, and how many of one person lately, next to the
 * number that fires the alarm CorebankAmlPartyNamesTried (ADR-0034). Only the highest count is shown, never whose it
 * is: the audit trail says that. Counted in memory, so a restart starts again from zero; the trail keeps every refusal.
 */
final class PartyNameRefusalMetrics implements PartyNameRefusalWatch {

    static final String MOST_BY_ONE_PERSON = "aml.party.name.refusals.most.by.one.person";
    static final String REFUSALS_METER = "aml.party.name.refusals";
    static final String ALERT_FROM = "aml.party.name.refusals.alert.from";

    private final PartyNameRefusalProperties properties;
    private final Clock clock;
    private final Counter refusals;
    private final Map<ActorId, List<Instant>> recent = new ConcurrentHashMap<>();

    PartyNameRefusalMetrics(PartyNameRefusalProperties properties, Clock clock, MeterRegistry meters) {
        this.properties = properties;
        this.clock = clock;
        this.refusals = Counter.builder(REFUSALS_METER).description("Notes refused because they name a party")
                .register(meters);
        Gauge.builder(MOST_BY_ONE_PERSON, this, PartyNameRefusalMetrics::mostByOnePerson)
                .description("The most notes of one person refused within the window because they name a party")
                .register(meters);
        Gauge.builder(ALERT_FROM, properties::alertFrom)
                .description("How many such refusals of one person fire the alarm")
                .register(meters);
    }

    @Override
    public void noticed(PartyNameRefusal refusal) {
        refusals.increment();
        forgetOld();
        recent.merge(refusal.writer(), List.of(refusal.at()),
                (earlier, latest) -> Stream.of(earlier, latest).flatMap(Collection::stream).toList());
    }

    private int mostByOnePerson() {
        forgetOld();
        return recent.values().stream().mapToInt(List::size).max().orElse(0);
    }

    private void forgetOld() {
        Instant oldestCounted = clock.instant().minus(properties.window());
        recent.keySet().forEach(person -> recent.computeIfPresent(person, (same, times) -> {
            List<Instant> counted = times.stream().filter(time -> !time.isBefore(oldestCounted)).toList();
            return counted.isEmpty() ? null : counted;
        }));
    }
}
