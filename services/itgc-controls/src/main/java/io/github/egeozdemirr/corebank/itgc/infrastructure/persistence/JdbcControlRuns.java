package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.SourceUnavailable;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The control runs with findings, samples and evidence; the database refuses to change or remove a row (V2, V4). */
@Repository
class JdbcControlRuns implements ControlRuns {

    private static final String RUN_ID = "runId";
    private static final String CONTROL_ID = "control_id";

    private final JdbcClient jdbc;
    private final JdbcFindings findings;
    private final JdbcExaminedItems items;

    JdbcControlRuns(JdbcClient jdbc, JdbcFindings findings, JdbcExaminedItems items) {
        this.jdbc = jdbc;
        this.findings = findings;
        this.items = items;
    }

    @Override
    public void add(ControlRun run) {
        switch (run.result()) {
            case Concluded concluded -> {
                insert(run, concluded.populationSize(), concluded.populationSha256(),
                        concluded.sample().seed());
                findings.add(run.id(), concluded);
                addUnavailableTests(run.id(), concluded.unavailableTests());
                items.addSample(run.id(), concluded.sample().items());
                items.addEvidence(run.id(), concluded.evidence());
            }
            case SourceUnavailable withoutSource -> insert(run, 0, null, null);
        }
    }

    private void insert(ControlRun run, int populationSize, String populationSha256, String sampleSeed) {
        jdbc.sql("""
                        INSERT INTO itgc_control_run (id, control_id, control_version, basis, outcome,
                                                      unavailable_reason, population_size, population_sha256,
                                                      sample_seed, started_at, finished_at)
                        VALUES (:runId, :controlId, :controlVersion, :basis, :outcome, :reason, :populationSize,
                                :populationSha256, :sampleSeed, :startedAt, :finishedAt)""")
                .param(RUN_ID, run.id())
                .param("controlId", run.control().id().value())
                .param("controlVersion", run.control().version())
                .param("basis", run.control().basis())
                .param("outcome", run.outcome().name())
                .param("reason", run.result().unavailableReason().map(Enum::name).orElse(null))
                .param("populationSize", populationSize)
                .param("populationSha256", populationSha256)
                .param("sampleSeed", sampleSeed)
                .param("startedAt", Timestamp.from(run.startedAt()))
                .param("finishedAt", Timestamp.from(run.finishedAt()))
                .update();
    }

    private void addUnavailableTests(UUID runId, List<UnavailableTest> tests) {
        for (UnavailableTest test : tests) {
            jdbc.sql("INSERT INTO itgc_unavailable_test (run_id, test, reason) VALUES (:runId, :test, :reason)")
                    .param(RUN_ID, runId)
                    .param("test", test.test())
                    .param("reason", test.reason().name())
                    .update();
        }
    }

    @Override
    public Optional<ControlRun> find(UUID id) {
        return jdbc.sql("SELECT * FROM itgc_control_run WHERE id = :runId")
                .param(RUN_ID, id)
                .query((row, rowNumber) -> new ControlRun(id, definition(row), instant(row, "started_at"),
                        instant(row, "finished_at"), result(id, row)))
                .optional();
    }

    private ControlResult result(UUID id, ResultSet row) throws SQLException {
        if (row.getString("population_sha256") == null) {
            return new SourceUnavailable(UnavailableReason.valueOf(row.getString("unavailable_reason")));
        }
        return new Concluded(row.getInt("population_size"), row.getString("population_sha256"),
                new Sample(row.getString("sample_seed"), items.sampleOf(id)), findings.of(id),
                findings.acceptedOf(id), unavailableTestsOf(id), items.evidenceOf(id));
    }

    private List<UnavailableTest> unavailableTestsOf(UUID runId) {
        return jdbc.sql("SELECT test, reason FROM itgc_unavailable_test WHERE run_id = :runId ORDER BY test")
                .param(RUN_ID, runId)
                .query((row, rowNumber) -> new UnavailableTest(row.getString("test"),
                        UnavailableReason.valueOf(row.getString("reason"))))
                .list();
    }

    @Override
    public List<ControlRunSummary> latest(ControlId control, int limit) {
        return jdbc.sql("""
                        SELECT r.*, (SELECT count(*) FROM itgc_finding f WHERE f.run_id = r.id) AS finding_count,
                               (SELECT count(*) FROM itgc_accepted_finding c WHERE c.run_id = r.id)
                                   AS accepted_finding_count
                        FROM itgc_control_run r
                        WHERE CAST(:controlId AS VARCHAR) IS NULL OR r.control_id = :controlId
                        ORDER BY r.finished_at DESC, r.id
                        LIMIT :limit""")
                .param("controlId", control == null ? null : control.value())
                .param("limit", limit)
                .query((row, rowNumber) -> summary(row))
                .list();
    }

    @Override
    public List<TrackedFinding> trackedFindings(Set<String> acceptancesInForce) {
        return findings.tracked(acceptancesInForce);
    }

    private static ControlRunSummary summary(ResultSet row) throws SQLException {
        String reason = row.getString("unavailable_reason");
        return new ControlRunSummary(row.getObject("id", UUID.class), definition(row),
                ControlOutcome.valueOf(row.getString("outcome")),
                reason == null ? null : UnavailableReason.valueOf(reason), row.getInt("population_size"),
                row.getInt("finding_count"), row.getInt("accepted_finding_count"), instant(row, "started_at"),
                instant(row, "finished_at"));
    }

    private static ControlDefinition definition(ResultSet row) throws SQLException {
        return new ControlDefinition(new ControlId(row.getString(CONTROL_ID)), row.getInt("control_version"),
                row.getString("basis"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getTimestamp(column).toInstant();
    }
}
