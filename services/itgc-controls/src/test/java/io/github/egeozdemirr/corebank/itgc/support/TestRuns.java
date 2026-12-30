package io.github.egeozdemirr.corebank.itgc.support;

import io.github.egeozdemirr.corebank.itgc.domain.control.AcceptedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.BeforePeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Control runs for tests: a population of numbered accounts, tested by a control named here. */
public final class TestRuns {

    public static final ControlId SOD = new ControlId("ITGC-SOD-01");
    public static final Instant FINISHED_AT = Instant.parse("2026-12-24T06:00:03Z");
    public static final String SEED = "5eed";
    public static final String UNUSED = "UNUSED_ACCOUNT";
    public static final String ACCEPTANCE = "RA-2026-001";
    /** Not the version in force, which the service registers when it starts. */
    public static final AuditPeriod PERIOD = new AuditPeriod(99, LocalDate.parse("2026-12-20"),
            ZoneId.of("Europe/Istanbul"), "a period for tests");
    private static final long RUN_SECONDS = 3;
    private static final int SAMPLE_SIZE = 2;

    private TestRuns() {
    }

    public static ExaminedItem account(int number) {
        return new ExaminedItem(new Subject("id-" + number, "login" + number),
                Map.of("realmRoles", "ROLE_" + number, "kind", "PERSON"));
    }

    public static Finding conflict(int account) {
        return new Finding("CONFLICTING_ROLES", account(account).subject(), "AML_ANALYST + AML_SUPERVISOR");
    }

    /** A run over three accounts that found what is given. */
    public static ControlRun concluded(ControlId control, Instant finishedAt, Finding... findings) {
        Population population = new Population(List.of(account(1), account(2), account(3)));
        return run(control, finishedAt, new ControlResult.Concluded(population.size(), population.sha256(),
                Sample.draw(population, SEED, SAMPLE_SIZE), List.of(findings), List.of(), List.of(),
                List.of(new EvidenceLine("NOTE", account(1))), BeforePeriod.NOTHING));
    }

    /** A run that found a conflict its owner accepted and one nobody did. */
    public static ControlRun partlyAccepted(ControlId control, Instant finishedAt, Finding accepted, Finding open) {
        Population population = new Population(List.of(account(1), account(2)));
        return run(control, finishedAt, new ControlResult.Concluded(population.size(), population.sha256(),
                Sample.draw(population, SEED, SAMPLE_SIZE), List.of(open, accepted),
                List.of(new AcceptedFinding(accepted, ACCEPTANCE)), List.of(), List.of(), BeforePeriod.NOTHING));
    }

    /** A run that found nothing in its period, and from before it a finding its owner accepted and an open one. */
    public static ControlRun cleanSinceThePeriod(ControlId control, Instant finishedAt, Finding accepted,
                                                 Finding open) {
        Population population = new Population(List.of(account(3)));
        return run(control, finishedAt, new ControlResult.Concluded(population.size(), population.sha256(),
                Sample.draw(population, SEED, SAMPLE_SIZE), List.of(), List.of(), List.of(), List.of(),
                new BeforePeriod(2, List.of(open, accepted), List.of(new AcceptedFinding(accepted, ACCEPTANCE)))));
    }

    /** A run whose source held nothing in the period to test, and one item from before it. */
    public static ControlRun nothingToTest(ControlId control, Instant finishedAt) {
        return overNothing(control, finishedAt, List.of(
                new UnavailableTest(UnavailableTest.WHOLE_POPULATION, UnavailableReason.NOTHING_TO_TEST)));
    }

    /** As runs over nothing were recorded before that was no verdict: EFFECTIVE. */
    public static ControlRun effectiveOnNothing(ControlId control, Instant finishedAt) {
        return overNothing(control, finishedAt, List.of());
    }

    private static ControlRun overNothing(ControlId control, Instant finishedAt, List<UnavailableTest> unanswered) {
        Population population = new Population(List.of());
        return run(control, finishedAt, new ControlResult.Concluded(0, population.sha256(),
                Sample.draw(population, SEED, SAMPLE_SIZE), List.of(), List.of(), unanswered, List.of(),
                new BeforePeriod(1, List.of(), List.of())));
    }

    /** A run over one account that could not run the test making UNUSED_ACCOUNT, and found what is given. */
    public static ControlRun withoutLogins(ControlId control, Instant finishedAt, Finding... findings) {
        Population population = new Population(List.of(account(1)));
        return run(control, finishedAt, new ControlResult.Concluded(population.size(), population.sha256(),
                Sample.draw(population, SEED, SAMPLE_SIZE), List.of(findings), List.of(),
                List.of(new UnavailableTest(UNUSED, UnavailableReason.OBSERVED_TOO_SHORT)), List.of(),
                BeforePeriod.NOTHING));
    }

    public static Finding unused(int account) {
        return new Finding(UNUSED, account(account).subject(), "no login for 60d");
    }

    public static ControlRun withoutSource(ControlId control, Instant finishedAt) {
        return withoutSource(control, finishedAt, UnavailableReason.NO_ANSWER);
    }

    public static ControlRun withoutSource(ControlId control, Instant finishedAt, UnavailableReason reason) {
        return run(control, finishedAt, new ControlResult.SourceUnavailable(reason));
    }

    private static ControlRun run(ControlId control, Instant finishedAt, ControlResult result) {
        return new ControlRun(UUID.randomUUID(), new ControlDefinition(control, 1, "sod-matrix v2"),
                Optional.of(PERIOD), finishedAt.minusSeconds(RUN_SECONDS), finishedAt, result);
    }
}
