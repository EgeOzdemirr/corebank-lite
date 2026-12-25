package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.SourceUnavailable;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The control runs with findings, samples and evidence; the database refuses to change or remove a row (V2, V4). */
@Repository
class JdbcControlRuns implements ControlRuns {

    private static final String RUN_ID = "runId";
    private static final String CONTROL_ID = "control_id";

    private final JdbcClient jdbc;
    private final JdbcExaminedItems items;

    JdbcControlRuns(JdbcClient jdbc, JdbcExaminedItems items) {
        this.jdbc = jdbc;
        this.items = items;
    }

    @Override
    public void add(ControlRun run) {
        switch (run.result()) {
            case Concluded concluded -> {
                insert(run, concluded.populationSize(), concluded.populationSha256(),
                        concluded.sample().seed());
                addFindings(run.id(), concluded.findings());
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

    private void addFindings(UUID runId, List<Finding> findings) {
        for (int line = 0; line < findings.size(); line++) {
            Finding finding = findings.get(line);
            jdbc.sql("""
                            INSERT INTO itgc_finding (run_id, line_number, code, subject_id, subject_name, matter)
                            VALUES (:runId, :line, :code, :subjectId, :subjectName, :matter)""")
                    .param(RUN_ID, runId)
                    .param("line", line + 1)
                    .param("code", finding.code())
                    .param("subjectId", finding.subject().id())
                    .param("subjectName", finding.subject().name())
                    .param("matter", finding.matter())
                    .update();
        }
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
                new Sample(row.getString("sample_seed"), items.sampleOf(id)), findingsOf(id),
                unavailableTestsOf(id), items.evidenceOf(id));
    }

    private List<Finding> findingsOf(UUID runId) {
        return jdbc.sql("SELECT * FROM itgc_finding WHERE run_id = :runId ORDER BY line_number")
                .param(RUN_ID, runId)
                .query((row, rowNumber) -> finding(row))
                .list();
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
                        SELECT r.*, (SELECT count(*) FROM itgc_finding f WHERE f.run_id = r.id) AS finding_count
                        FROM itgc_control_run r
                        WHERE CAST(:controlId AS VARCHAR) IS NULL OR r.control_id = :controlId
                        ORDER BY r.finished_at DESC, r.id
                        LIMIT :limit""")
                .param("controlId", control == null ? null : control.value())
                .param("limit", limit)
                .query((row, rowNumber) -> summary(row))
                .list();
    }

    /** A finding is open if the latest run that had an answer to its test has it; the others are left out. */
    @Override
    public List<TrackedFinding> trackedFindings() {
        return jdbc.sql("""
                        WITH test AS (
                            SELECT DISTINCT r.control_id, f.code
                            FROM itgc_finding f
                            JOIN itgc_control_run r ON r.id = f.run_id),
                        latest_answer AS (
                            SELECT DISTINCT ON (t.control_id, t.code) t.control_id, t.code, r.id
                            FROM test t
                            JOIN itgc_control_run r ON r.control_id = t.control_id
                            WHERE r.population_sha256 IS NOT NULL
                              AND NOT EXISTS (SELECT 1 FROM itgc_unavailable_test u
                                              WHERE u.run_id = r.id AND u.test = t.code)
                            ORDER BY t.control_id, t.code, r.finished_at DESC, r.id)
                        SELECT r.control_id, f.code, f.subject_id, f.matter,
                               (array_agg(f.subject_name ORDER BY r.finished_at DESC))[1] AS subject_name,
                               bool_or(r.id = a.id) AS is_open,
                               min(r.finished_at) AS first_found_at, max(r.finished_at) AS last_found_at
                        FROM itgc_finding f
                        JOIN itgc_control_run r ON r.id = f.run_id
                        JOIN latest_answer a ON a.control_id = r.control_id AND a.code = f.code
                        GROUP BY r.control_id, f.code, f.subject_id, f.matter
                        ORDER BY is_open DESC, last_found_at DESC, r.control_id, f.code, f.subject_id, f.matter""")
                .query((row, rowNumber) -> new TrackedFinding(new ControlId(row.getString(CONTROL_ID)), finding(row),
                        row.getBoolean("is_open") ? FindingState.OPEN : FindingState.RESOLVED,
                        instant(row, "first_found_at"), instant(row, "last_found_at")))
                .list();
    }

    private static ControlRunSummary summary(ResultSet row) throws SQLException {
        String reason = row.getString("unavailable_reason");
        return new ControlRunSummary(row.getObject("id", UUID.class), definition(row),
                ControlOutcome.valueOf(row.getString("outcome")),
                reason == null ? null : UnavailableReason.valueOf(reason), row.getInt("population_size"),
                row.getInt("finding_count"), instant(row, "started_at"), instant(row, "finished_at"));
    }

    private static ControlDefinition definition(ResultSet row) throws SQLException {
        return new ControlDefinition(new ControlId(row.getString(CONTROL_ID)), row.getInt("control_version"),
                row.getString("basis"));
    }

    private static Finding finding(ResultSet row) throws SQLException {
        return new Finding(row.getString("code"), subject(row), row.getString("matter"));
    }

    private static Subject subject(ResultSet row) throws SQLException {
        return new Subject(row.getString("subject_id"), row.getString("subject_name"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getTimestamp(column).toInstant();
    }
}
