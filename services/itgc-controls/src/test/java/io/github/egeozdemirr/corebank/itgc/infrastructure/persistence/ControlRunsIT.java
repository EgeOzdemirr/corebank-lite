package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.itgc.application.AuditPeriodVersions;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunEvents;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunRecorder;
import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.RunCounts;
import io.github.egeozdemirr.corebank.itgc.application.RunHistory;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.RunSpan;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.itgc.support.TestRuns;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Runs in PostgreSQL: kept whole and for good, followed from run to run, and announced with what is stored. */
@SpringBootTest
@Import(PostgresContainerConfiguration.class)
class ControlRunsIT {

    private static final Duration SIX_HOURS = Duration.ofHours(6);

    @Autowired
    private ControlRunRecorder recorder;

    @Autowired
    private ControlRuns runs;

    @Autowired
    private RunHistory history;

    @Autowired
    private ControlRunEvents events;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private AuditPeriodVersions periods;

    @BeforeEach
    void registerThePeriod() {
        periods.addIfAbsent(TestRuns.PERIOD, TestRuns.FINISHED_AT);
    }

    @Test
    void aRunIsReadAsItWasStored() {
        ControlRun run = TestRuns.concluded(new ControlId("ITGC-TA-01"), TestRuns.FINISHED_AT, TestRuns.conflict(1),
                TestRuns.conflict(2));
        ControlRun withoutSource = TestRuns.withoutSource(new ControlId("ITGC-TA-01"), TestRuns.FINISHED_AT);

        recorder.record(run);
        recorder.record(withoutSource);

        assertThat(runs.find(run.id())).hasValue(run);
        assertThat(runs.find(withoutSource.id())).hasValue(withoutSource);
        assertThat(runs.find(UUID.randomUUID())).isEmpty();
    }

    @Test
    void theLatestRunsComeFirst_ofOneControlOrOfAll() {
        ControlId control = new ControlId("ITGC-TB-01");
        ControlRun older = TestRuns.concluded(control, TestRuns.FINISHED_AT, TestRuns.conflict(1));
        ControlRun newer = TestRuns.withoutSource(control, TestRuns.FINISHED_AT.plus(SIX_HOURS));
        recorder.record(older);
        recorder.record(newer);

        assertThat(runs.latest(control, 10)).containsExactly(
                new ControlRunSummary(newer.id(), newer.control(), TestRuns.PERIOD, ControlOutcome.SOURCE_UNAVAILABLE,
                        UnavailableReason.NO_ANSWER, RunCounts.NONE, RunCounts.NONE, newer.startedAt(),
                        newer.finishedAt()),
                new ControlRunSummary(older.id(), older.control(), TestRuns.PERIOD, ControlOutcome.NOT_EFFECTIVE, null,
                        new RunCounts(3, 1, 0), RunCounts.NONE, older.startedAt(), older.finishedAt()));
        assertThat(runs.latest(control, 1)).extracting(ControlRunSummary::id).containsExactly(newer.id());
        assertThat(runs.latest(null, 100)).extracting(ControlRunSummary::id).contains(newer.id(), older.id());
    }

    /** Found, still found, gone; a run without its source in between leaves everything as it was. */
    @Test
    void aFindingStaysOpenUntilARunWithAVerdictNoLongerFindsIt() {
        ControlId control = new ControlId("ITGC-TC-01");
        Finding fixed = TestRuns.conflict(1);
        Finding kept = TestRuns.conflict(2);
        Instant second = TestRuns.FINISHED_AT.plus(SIX_HOURS);
        Instant third = second.plus(SIX_HOURS);
        recorder.record(TestRuns.concluded(control, TestRuns.FINISHED_AT, fixed, kept));
        recorder.record(TestRuns.withoutSource(control, second));
        assertThat(findingsOf(control)).extracting(TrackedFinding::state)
                .containsExactly(FindingState.OPEN, FindingState.OPEN);

        recorder.record(TestRuns.concluded(control, third, kept));

        assertThat(findingsOf(control)).containsExactly(
                new TrackedFinding(control, kept, FindingState.OPEN, false, null, TestRuns.FINISHED_AT, third,
                        null),
                new TrackedFinding(control, fixed, FindingState.RESOLVED, false, null, TestRuns.FINISHED_AT,
                        TestRuns.FINISHED_AT, third));
    }

    /** Each time has its own opening and resolution; what a run could not test, it did not resolve. */
    @Test
    void aFindingThatComesBack_isANewLineWithATimeOfItsOwn() {
        ControlId control = new ControlId("ITGC-TN-01");
        Finding returning = TestRuns.unused(1);
        Instant second = TestRuns.FINISHED_AT.plus(SIX_HOURS);
        Instant untested = second.plus(SIX_HOURS);
        Instant gone = untested.plus(SIX_HOURS);
        Instant stillGone = gone.plus(SIX_HOURS);
        Instant back = stillGone.plus(SIX_HOURS);
        recorder.record(TestRuns.concluded(control, TestRuns.FINISHED_AT, returning));
        recorder.record(TestRuns.concluded(control, second, returning));
        recorder.record(TestRuns.withoutLogins(control, untested));
        recorder.record(TestRuns.concluded(control, gone));
        recorder.record(TestRuns.concluded(control, stillGone));
        recorder.record(TestRuns.concluded(control, back, returning));

        assertThat(findingsOf(control)).containsExactly(
                new TrackedFinding(control, returning, FindingState.OPEN, false, null, back, back, null),
                new TrackedFinding(control, returning, FindingState.RESOLVED, false, null, TestRuns.FINISHED_AT,
                        second, gone));
    }

    /** A test may find some breaches and have no answer for the rest: what it did find is open. */
    @Test
    void aFindingOfARunThatCouldNotTestEverything_isOpen() {
        ControlId control = new ControlId("ITGC-TO-01");

        recorder.record(TestRuns.withoutLogins(control, TestRuns.FINISHED_AT, TestRuns.unused(1)));

        assertThat(findingsOf(control)).extracting(TrackedFinding::state, TrackedFinding::resolvedAt)
                .containsExactly(tuple(FindingState.OPEN, null));
    }

    @Test
    void theHistoryOfAControl_isEveryRunAndWhetherItCameToAVerdict() {
        ControlId control = new ControlId("ITGC-TP-01");
        Instant second = TestRuns.FINISHED_AT.plus(SIX_HOURS);
        Instant third = second.plus(SIX_HOURS);
        recorder.record(TestRuns.withoutSource(control, third));
        recorder.record(TestRuns.concluded(control, TestRuns.FINISHED_AT, TestRuns.conflict(1)));
        recorder.record(TestRuns.withoutLogins(control, second));

        assertThat(history.of(control)).extracting(RunSpan::finishedAt, RunSpan::conclusion).containsExactly(
                tuple(TestRuns.FINISHED_AT, Conclusion.VERDICT), tuple(second, Conclusion.NO_ANSWER),
                tuple(third, Conclusion.NO_ANSWER));
        assertThat(history.of(new ControlId("ITGC-TQ-01"))).isEmpty();
    }

    /** An old clean verdict about nothing is read as it was recorded, and marked; the new runs give none. */
    @Test
    void aRunOverNothing_isStoredAsItWasJudged() {
        ControlId control = new ControlId("ITGC-TS-01");
        ControlRun old = TestRuns.effectiveOnNothing(control, TestRuns.FINISHED_AT);
        ControlRun now = TestRuns.nothingToTest(control, TestRuns.FINISHED_AT.plus(SIX_HOURS));
        recorder.record(old);
        recorder.record(now);

        assertThat(runs.find(old.id())).hasValue(old);
        assertThat(runs.find(now.id())).hasValue(now);
        assertThat(runs.latest(control, 2)).extracting(ControlRunSummary::outcome, ControlRunSummary::conclusion)
                .containsExactly(tuple(ControlOutcome.SOURCE_UNAVAILABLE, Conclusion.NOTHING_TO_TEST),
                        tuple(ControlOutcome.EFFECTIVE, Conclusion.VERDICT_ON_NOTHING));
        assertThat(history.of(control)).extracting(RunSpan::conclusion)
                .containsExactly(Conclusion.VERDICT_ON_NOTHING, Conclusion.NOTHING_TO_TEST);
        String event = storedEvent(now);
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, event))
                .isEmpty();
        assertThat(jsonMapper.readTree(event).path("payload").path("unavailableTests").path(0).path("reason")
                .asString()).isEqualTo(UnavailableReason.NOTHING_TO_TEST.name());
    }

    /** With nothing to test a run says nothing about what was found before. */
    @Test
    void aRunWithNothingToTest_resolvesNoFinding() {
        ControlId control = new ControlId("ITGC-TU-01");
        recorder.record(TestRuns.concluded(control, TestRuns.FINISHED_AT, TestRuns.conflict(1)));

        recorder.record(TestRuns.nothingToTest(control, TestRuns.FINISHED_AT.plus(SIX_HOURS)));

        assertThat(findingsOf(control)).extracting(TrackedFinding::state).containsExactly(FindingState.OPEN);
    }

    /**
     * What the owner accepted is still found, counted apart and followed under its own state, until the acceptance
     * ends: then it is open again at once, also if no later run could read the source.
     */
    @Test
    void anAcceptedFinding_isOpenAgainOnceItsAcceptanceEnds() {
        ControlId control = new ControlId("ITGC-TK-01");
        Finding accepted = TestRuns.conflict(1);
        Finding open = TestRuns.conflict(2);
        ControlRun run = TestRuns.partlyAccepted(control, TestRuns.FINISHED_AT, accepted, open);

        recorder.record(run);
        recorder.record(TestRuns.withoutSource(control, TestRuns.FINISHED_AT.plus(SIX_HOURS)));

        assertThat(runs.find(run.id())).hasValue(run);
        assertThat(runs.latest(control, 2).getLast()).satisfies(summary -> {
            assertThat(summary.outcome()).isEqualTo(ControlOutcome.NOT_EFFECTIVE);
            assertThat(summary.counts().findings()).isEqualTo(2);
            assertThat(summary.counts().acceptedFindings()).isOne();
        });
        String event = storedEvent(run);
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, event))
                .isEmpty();
        assertThat(jsonMapper.readTree(event).path("payload").path("acceptedFindingCount").asInt()).isOne();
        assertThat(findingsOf(control, Set.of(TestRuns.ACCEPTANCE)))
                .extracting(TrackedFinding::finding, TrackedFinding::state, TrackedFinding::riskAcceptanceId)
                .containsExactly(tuple(open, FindingState.OPEN, null),
                        tuple(accepted, FindingState.RISK_ACCEPTED, TestRuns.ACCEPTANCE));
        assertThat(findingsOf(control, Set.of())).extracting(TrackedFinding::state, TrackedFinding::riskAcceptanceId)
                .containsOnly(tuple(FindingState.OPEN, null));
    }

    /** On record, listed last and marked, and in none of the counts the outcome rests on. */
    @Test
    void whatHappenedBeforeThePeriod_isStoredCountedAndAnnouncedApart() {
        ControlId control = new ControlId("ITGC-TL-01");
        Finding accepted = TestRuns.conflict(1);
        Finding open = TestRuns.conflict(2);
        ControlRun run = TestRuns.cleanSinceThePeriod(control, TestRuns.FINISHED_AT, accepted, open);

        recorder.record(run);

        assertThat(runs.find(run.id())).hasValue(run);
        assertThat(runs.latest(control, 1)).singleElement().satisfies(summary -> {
            assertThat(summary.outcome()).isEqualTo(ControlOutcome.EFFECTIVE);
            assertThat(summary.counts()).isEqualTo(new RunCounts(1, 0, 0));
            assertThat(summary.beforePeriod()).isEqualTo(new RunCounts(2, 2, 1));
        });
        assertThat(findingsOf(control, Set.of(TestRuns.ACCEPTANCE)))
                .extracting(TrackedFinding::finding, TrackedFinding::state, TrackedFinding::beforePeriod)
                .containsExactly(tuple(open, FindingState.OPEN, true),
                        tuple(accepted, FindingState.RISK_ACCEPTED, true));
        String event = storedEvent(run);
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, event))
                .isEmpty();
        JsonNode payload = jsonMapper.readTree(event).path("payload");
        assertThat(payload.path("findingCount").asInt()).isZero();
        assertThat(payload.path("findingCountBeforePeriod").asInt()).isEqualTo(2);
        assertThat(payload.path("auditPeriodVersion").asInt()).isEqualTo(TestRuns.PERIOD.version());
        assertThat(Instant.parse(payload.path("auditPeriodStart").asString()))
                .isEqualTo(TestRuns.PERIOD.startsAt());
    }

    /** The runs from before there were periods judged everything they found; they are still read that way. */
    @Test
    void aRunWithoutAPeriod_isReadAsOne() {
        ControlRun withPeriod = TestRuns.concluded(new ControlId("ITGC-TM-01"), TestRuns.FINISHED_AT);
        ControlRun run = new ControlRun(withPeriod.id(), withPeriod.control(), Optional.empty(),
                withPeriod.startedAt(), withPeriod.finishedAt(), withPeriod.result());

        recorder.record(run);

        assertThat(runs.find(run.id())).hasValue(run);
        assertThat(runs.latest(run.control().id(), 1)).extracting(ControlRunSummary::period).containsOnlyNulls();
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1,
                storedEvent(run))).isEmpty();
    }

    /** Six hours later the realm has lost its logins: nobody knows whether the account is used, so it stays found. */
    @Test
    void aFindingStaysOpenWhileItsOwnTestHasNoAnswer() {
        ControlId control = new ControlId("ITGC-TH-01");
        Finding unused = TestRuns.unused(1);
        Finding conflict = TestRuns.conflict(1);
        Instant second = TestRuns.FINISHED_AT.plus(SIX_HOURS);
        recorder.record(TestRuns.concluded(control, TestRuns.FINISHED_AT, unused, conflict));

        ControlRun withoutLogins = TestRuns.withoutLogins(control, second);
        recorder.record(withoutLogins);

        assertThat(runs.find(withoutLogins.id())).hasValue(withoutLogins);
        assertThat(runs.latest(control, 1)).singleElement().satisfies(run -> {
            assertThat(run.outcome()).isEqualTo(ControlOutcome.SOURCE_UNAVAILABLE);
            assertThat(run.unavailableReason()).isEqualTo(UnavailableReason.OBSERVED_TOO_SHORT);
            assertThat(run.counts().population()).isOne();
        });
        assertThat(findingsOf(control)).extracting(TrackedFinding::finding, TrackedFinding::state)
                .containsExactlyInAnyOrder(tuple(unused, FindingState.OPEN), tuple(conflict, FindingState.RESOLVED));

        recorder.record(TestRuns.concluded(control, second.plus(SIX_HOURS)));
        assertThat(findingsOf(control)).extracting(TrackedFinding::state).containsOnly(FindingState.RESOLVED);
    }

    @Test
    void theEventNamesTheTestsWithoutAnAnswer_withAndWithoutFindings() {
        ControlRun nothingFound = TestRuns.withoutLogins(new ControlId("ITGC-TI-01"), TestRuns.FINISHED_AT);
        ControlRun found = TestRuns.withoutLogins(new ControlId("ITGC-TI-01"), TestRuns.FINISHED_AT,
                TestRuns.conflict(1));
        recorder.record(nothingFound);
        recorder.record(found);

        for (ControlRun run : List.of(nothingFound, found)) {
            String event = storedEvent(run);
            assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, event))
                    .isEmpty();
            JsonNode payload = jsonMapper.readTree(event).path("payload");
            assertThat(payload.path("outcome").asString()).isEqualTo(run.outcome().name());
            assertThat(payload.path("unavailableTests").path(0).path("test").asString()).isEqualTo(TestRuns.UNUSED);
        }
    }

    /** The audit trail gets the verdict and the counts; whom it is about stays here. */
    @Test
    void theStoredEventConformsToItsContract_andNamesNobody() {
        ControlRun run = TestRuns.concluded(new ControlId("ITGC-TD-01"), TestRuns.FINISHED_AT, TestRuns.conflict(1));

        recorder.record(run);

        String event = storedEvent(run);
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, event))
                .isEmpty();
        assertThat(event).doesNotContain("login1", "id-1", "AML_ANALYST");
        JsonNode envelope = jsonMapper.readTree(event);
        assertThat(envelope.path("actorUserId").asString()).isEqualTo("system:itgc-td-01");
        assertThat(envelope.path("correlationId").asString()).isEqualTo(run.id().toString());
        assertThat(envelope.path("payload").path("outcome").asString()).isEqualTo("NOT_EFFECTIVE");
        assertThat(envelope.path("payload").path("findingCount").asInt()).isOne();
    }

    @Test
    void aRunWithoutItsSource_isAnnouncedWithTheReason() {
        ControlRun run = TestRuns.withoutSource(new ControlId("ITGC-TE-01"), TestRuns.FINISHED_AT);

        recorder.record(run);

        String event = storedEvent(run);
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, event))
                .isEmpty();
        assertThat(jsonMapper.readTree(event).path("payload").path("unavailableReason").asString())
                .isEqualTo("NO_ANSWER");
    }

    /** The run keeps the exact reason; the event's contract is older than the last three and names the wider one. */
    @ParameterizedTest
    @EnumSource(UnavailableReason.class)
    void everyReasonIsStored_andAnnouncedAsTheContractKnowsIt(UnavailableReason reason) {
        ControlRun run = TestRuns.withoutSource(new ControlId("ITGC-TJ-01"), TestRuns.FINISHED_AT, reason);

        recorder.record(run);

        assertThat(runs.find(run.id())).hasValue(run);
        String event = storedEvent(run);
        assertThat(new ContractSchemaValidator().validate(EventCatalog.ITGC_CONTROL_RUN_COMPLETED_V1, event))
                .isEmpty();
        assertThat(jsonMapper.readTree(event).path("payload").path("unavailableReason").asString())
                .isEqualTo(reason.announcedAs().name());
    }

    @Test
    void anEventOutsideTheRunsTransaction_isRefused() {
        ControlRun run = TestRuns.withoutSource(new ControlId("ITGC-TF-01"), TestRuns.FINISHED_AT);

        assertThatThrownBy(() -> events.completed(run)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UPDATE itgc_control_run SET outcome = 'EFFECTIVE'", "DELETE FROM itgc_finding",
        "UPDATE itgc_finding SET matter = 'changed'", "DELETE FROM itgc_sample", "UPDATE itgc_sample SET facts = '{}'",
        "TRUNCATE itgc_control_run CASCADE", "TRUNCATE itgc_finding CASCADE", "TRUNCATE itgc_sample",
        "UPDATE itgc_evidence SET kind = 'changed'", "DELETE FROM itgc_evidence", "TRUNCATE itgc_evidence",
        "UPDATE itgc_unavailable_test SET reason = 'changed'", "DELETE FROM itgc_unavailable_test",
        "TRUNCATE itgc_unavailable_test", "UPDATE itgc_accepted_finding SET acceptance_id = 'changed'",
        "DELETE FROM itgc_accepted_finding", "TRUNCATE itgc_accepted_finding"})
    void theDatabaseRefusesToChangeOrRemoveEvidence(String statement) {
        recorder.record(TestRuns.concluded(new ControlId("ITGC-TG-01"), TestRuns.FINISHED_AT, TestRuns.conflict(1)));
        recorder.record(TestRuns.withoutLogins(new ControlId("ITGC-TG-01"), TestRuns.FINISHED_AT));
        recorder.record(TestRuns.partlyAccepted(new ControlId("ITGC-TG-01"), TestRuns.FINISHED_AT,
                TestRuns.conflict(1), TestRuns.conflict(2)));

        assertThatThrownBy(() -> jdbc.sql(statement).update()).isInstanceOf(DataAccessException.class)
                .hasMessageContaining("append-only");
    }

    private List<TrackedFinding> findingsOf(ControlId control) {
        return findingsOf(control, Set.of());
    }

    private List<TrackedFinding> findingsOf(ControlId control, Set<String> acceptancesInForce) {
        return runs.trackedFindings(acceptancesInForce).stream()
                .filter(tracked -> tracked.control().equals(control)).toList();
    }

    private String storedEvent(ControlRun run) {
        return new String(jdbc.sql("SELECT payload_ciphertext FROM outbox_event WHERE aggregate_id = :runId")
                .param("runId", run.id()).query(byte[].class).single(), StandardCharsets.UTF_8);
    }
}
