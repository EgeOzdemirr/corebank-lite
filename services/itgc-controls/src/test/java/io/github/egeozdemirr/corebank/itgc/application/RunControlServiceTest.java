package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.acceptance.RiskAcceptances;
import io.github.egeozdemirr.corebank.itgc.domain.control.BeforePeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class RunControlServiceTest {

    private static final int SAMPLE_SIZE = 2;

    private final RecordedRuns records = new RecordedRuns();
    private final RunControlService service = new RunControlService(new ControlRunRecorder(records, records),
            () -> TestRuns.SEED, new SamplingPolicy(SAMPLE_SIZE), TestRuns.PERIOD,
            Clock.fixed(TestRuns.FINISHED_AT, ZoneOffset.UTC));

    @Test
    void aRunKeepsTheWholePopulationsSizeItsDigestAndASample() {
        Population population = new Population(List.of(TestRuns.account(1), TestRuns.account(2),
                TestRuns.account(3)));

        ControlRun run = service.run(control(() -> new Examination(population, List.of())));

        assertThat(run.outcome()).isEqualTo(ControlOutcome.EFFECTIVE);
        assertThat(run.result()).isInstanceOfSatisfying(ControlResult.Concluded.class, concluded -> {
            assertThat(concluded.populationSize()).isEqualTo(3);
            assertThat(concluded.populationSha256()).isEqualTo(population.sha256());
            assertThat(concluded.sample().seed()).isEqualTo(TestRuns.SEED);
            assertThat(concluded.sample().items()).hasSize(SAMPLE_SIZE);
        });
        assertThat(records.stored).containsExactly(run);
        assertThat(records.announced).containsExactly(run);
    }

    @Test
    void findingsMakeTheControlNotEffective() {
        Finding finding = TestRuns.conflict(1);

        ControlRun run = service.run(control(() -> new Examination(new Population(List.of(TestRuns.account(1))),
                List.of(finding))));

        assertThat(run.outcome()).isEqualTo(ControlOutcome.NOT_EFFECTIVE);
        assertThat(records.announced).containsExactly(run);
    }

    /** Every control's verdict, sample and counts are the period's; what came before stands apart. */
    @Test
    void whatHappenedBeforeThePeriod_isKeptApart() {
        Population population = new Population(List.of(TestRuns.account(1), TestRuns.account(2)),
                Map.of(TestRuns.account(1).subject(), TestRuns.PERIOD.startsAt().minusSeconds(1),
                        TestRuns.account(2).subject(), TestRuns.PERIOD.startsAt()));

        ControlRun run = service.run(control(() -> new Examination(population, List.of(TestRuns.conflict(1)))));

        assertThat(run.period()).hasValue(TestRuns.PERIOD);
        assertThat(run.outcome()).isEqualTo(ControlOutcome.EFFECTIVE);
        assertThat(run.result()).isInstanceOfSatisfying(ControlResult.Concluded.class, concluded -> {
            assertThat(concluded.populationSize()).isOne();
            assertThat(concluded.sample().items()).containsExactly(TestRuns.account(2));
            assertThat(concluded.beforePeriod()).isEqualTo(
                    new BeforePeriod(1, List.of(TestRuns.conflict(1)), List.of()));
        });
    }

    /** An empty period proves nothing: no verdict, and what came before it stays on record. */
    @Test
    void aPeriodWithNothingToTest_givesNoVerdict() {
        Population population = new Population(List.of(TestRuns.account(1)),
                Map.of(TestRuns.account(1).subject(), TestRuns.PERIOD.startsAt().minusSeconds(1)));

        ControlRun run = service.run(control(() -> new Examination(population, List.of(TestRuns.conflict(1)))));

        assertThat(run.outcome()).isEqualTo(ControlOutcome.SOURCE_UNAVAILABLE);
        assertThat(run.result().unavailableReason()).hasValue(UnavailableReason.NOTHING_TO_TEST);
        assertThat(run.result()).isInstanceOfSatisfying(ControlResult.Concluded.class, concluded ->
                assertThat(concluded.beforePeriod().findings()).containsExactly(TestRuns.conflict(1)));
        assertThat(records.announced).containsExactly(run);
    }

    /** A run that never happened is a finding about no item; and a test without an answer says why itself. */
    @Test
    void findingsAndUnansweredTests_standWithoutAPopulation() {
        Population empty = new Population(List.of());
        UnavailableTest unanswered = new UnavailableTest(TestRuns.UNUSED, UnavailableReason.NO_ANSWER);

        ControlRun found = service.run(control(() -> new Examination(empty, List.of(TestRuns.conflict(1)))));
        ControlRun noAnswer = service.run(control(() ->
                new Examination(empty, List.of(), List.of(unanswered), List.of())));

        assertThat(found.outcome()).isEqualTo(ControlOutcome.NOT_EFFECTIVE);
        assertThat(noAnswer.result().unavailableReason()).hasValue(UnavailableReason.NO_ANSWER);
    }

    /** No answer is on record as no answer, and never as a control without findings. */
    @Test
    void anUnavailableSourceIsRecordedWithItsReason() {
        ControlRun run = service.run(control(() -> {
            throw new SourceUnavailableException(UnavailableReason.ACCESS_REFUSED);
        }));

        assertThat(run.result()).isEqualTo(new ControlResult.SourceUnavailable(UnavailableReason.ACCESS_REFUSED));
        assertThat(records.stored).containsExactly(run);
        assertThat(records.announced).containsExactly(run);
    }

    /** A programming error is no verdict and no missing source: the job fails and nothing is recorded. */
    @Test
    void anyOtherFailureRecordsNothing() {
        ItgcControl broken = control(() -> {
            throw new IllegalStateException("a defect");
        });

        assertThatThrownBy(() -> service.run(broken)).isInstanceOf(IllegalStateException.class);
        assertThat(records.stored).isEmpty();
    }

    @Test
    void theSampleSizeIsPositive() {
        assertThatThrownBy(() -> new SamplingPolicy(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anUnknownRunIsNotFound() {
        ControlRunQueryService queries = new ControlRunQueryService(records,
                new RiskAcceptances(1, List.of()), Clock.systemUTC());
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> queries.get(unknown)).isInstanceOf(ControlRunNotFoundException.class);
    }

    private static ItgcControl control(Supplier<Examination> examination) {
        return new ItgcControl() {
            @Override
            public ControlDefinition definition() {
                return new ControlDefinition(TestRuns.SOD, 1, "sod-matrix v2");
            }

            @Override
            public String title() {
                return "a control for tests";
            }

            @Override
            public Examination examine() {
                return examination.get();
            }
        };
    }

    private static final class RecordedRuns implements ControlRuns, ControlRunEvents {

        private final List<ControlRun> stored = new ArrayList<>();
        private final List<ControlRun> announced = new ArrayList<>();

        @Override
        public void add(ControlRun run) {
            stored.add(run);
        }

        @Override
        public void completed(ControlRun run) {
            announced.add(run);
        }

        @Override
        public Optional<ControlRun> find(UUID id) {
            return stored.stream().filter(run -> run.id().equals(id)).findFirst();
        }

        @Override
        public List<ControlRunSummary> latest(ControlId control, int limit) {
            return List.of();
        }

        @Override
        public List<ControlRunSummary> finishedSince(Instant start) {
            return List.of();
        }

        @Override
        public Optional<ControlRun> latestConcluded(ControlId control, Instant start) {
            return Optional.empty();
        }

        @Override
        public List<TrackedFinding> trackedFindings(Set<String> acceptancesInForce) {
            return List.of();
        }
    }
}
