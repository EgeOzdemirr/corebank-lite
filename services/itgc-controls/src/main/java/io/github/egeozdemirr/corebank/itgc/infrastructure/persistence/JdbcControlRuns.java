package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunSummary;
import io.github.egeozdemirr.corebank.itgc.application.ControlRuns;
import io.github.egeozdemirr.corebank.itgc.application.RunCounts;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.SourceUnavailable;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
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
    private static final String START = "start";
    /** The runs with their period and how much each found. */
    private static final String SUMMARIES = """
            SELECT r.*, p.*, n.*
            FROM itgc_control_run r
            LEFT JOIN audit_period_version p ON p.version = r.period_version
            CROSS JOIN LATERAL (
                SELECT count(*) FILTER (WHERE NOT f.before_period) AS findings,
                       count(c.run_id) FILTER (WHERE NOT f.before_period) AS accepted_findings,
                       count(*) FILTER (WHERE f.before_period) AS findings_before,
                       count(c.run_id) FILTER (WHERE f.before_period) AS accepted_findings_before
                FROM itgc_finding f
                LEFT JOIN itgc_accepted_finding c ON c.run_id = f.run_id AND c.line_number = f.line_number
                WHERE f.run_id = r.id) n
            """;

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
                insert(run, concluded);
                findings.add(run.id(), concluded);
                addUnavailableTests(run.id(), concluded.unavailableTests());
                items.addSample(run.id(), concluded.sample().items());
                items.addEvidence(run.id(), concluded.evidence());
            }
            case SourceUnavailable withoutSource -> insert(run, null);
        }
    }

    /** @param concluded {@code null} for a run without its source */
    private void insert(ControlRun run, Concluded concluded) {
        Optional<Concluded> verdict = Optional.ofNullable(concluded);
        jdbc.sql("""
                        INSERT INTO itgc_control_run (id, control_id, control_version, basis, period_version,
                                                      outcome, unavailable_reason, population_size,
                                                      population_before_period, population_sha256, sample_seed,
                                                      started_at, finished_at)
                        VALUES (:runId, :controlId, :controlVersion, :basis, :periodVersion, :outcome, :reason,
                                :populationSize, :populationBeforePeriod, :populationSha256, :sampleSeed,
                                :startedAt, :finishedAt)""")
                .param(RUN_ID, run.id())
                .param("controlId", run.control().id().value())
                .param("controlVersion", run.control().version())
                .param("basis", run.control().basis())
                .param("periodVersion", run.period().map(AuditPeriod::version).orElse(null))
                .param("outcome", run.outcome().name())
                .param("reason", run.result().unavailableReason().map(Enum::name).orElse(null))
                .param("populationSize", verdict.map(Concluded::populationSize).orElse(0))
                .param("populationBeforePeriod", verdict.map(found -> found.beforePeriod().populationSize()).orElse(0))
                .param("populationSha256", verdict.map(Concluded::populationSha256).orElse(null))
                .param("sampleSeed", verdict.map(found -> found.sample().seed()).orElse(null))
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
        return jdbc.sql("""
                        SELECT r.*, p.* FROM itgc_control_run r
                        LEFT JOIN audit_period_version p ON p.version = r.period_version
                        WHERE r.id = :runId""")
                .param(RUN_ID, id)
                .query((row, rowNumber) -> new ControlRun(id, definition(row),
                        JdbcAuditPeriodVersions.periodOf(row), instant(row, "started_at"), instant(row, "finished_at"),
                        result(id, row)))
                .optional();
    }

    private ControlResult result(UUID id, ResultSet row) throws SQLException {
        if (row.getString("population_sha256") == null) {
            return new SourceUnavailable(UnavailableReason.valueOf(row.getString("unavailable_reason")));
        }
        return new Concluded(row.getInt("population_size"), row.getString("population_sha256"),
                new Sample(row.getString("sample_seed"), items.sampleOf(id)), findings.of(id),
                findings.acceptedOf(id), unavailableTestsOf(id), items.evidenceOf(id),
                findings.beforePeriod(id, row.getInt("population_before_period")));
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
        return jdbc.sql(SUMMARIES + """
                        WHERE CAST(:controlId AS VARCHAR) IS NULL OR r.control_id = :controlId
                        ORDER BY r.finished_at DESC, r.id
                        LIMIT :limit""")
                .param("controlId", control == null ? null : control.value())
                .param("limit", limit)
                .query((row, rowNumber) -> summary(row))
                .list();
    }

    @Override
    public List<ControlRunSummary> finishedSince(Instant start) {
        return jdbc.sql(SUMMARIES + "WHERE r.finished_at >= :start ORDER BY r.finished_at, r.id")
                .param(START, Timestamp.from(start))
                .query((row, rowNumber) -> summary(row))
                .list();
    }

    @Override
    public Optional<ControlRun> latestConcluded(ControlId control, Instant start) {
        return jdbc.sql("""
                        SELECT id FROM itgc_control_run
                        WHERE control_id = :controlId AND population_sha256 IS NOT NULL AND finished_at >= :start
                        ORDER BY finished_at DESC, id LIMIT 1""")
                .param("controlId", control.value())
                .param(START, Timestamp.from(start))
                .query(UUID.class).optional().flatMap(this::find);
    }

    @Override
    public List<TrackedFinding> trackedFindings(Set<String> acceptancesInForce) {
        return findings.tracked(acceptancesInForce);
    }

    private static ControlRunSummary summary(ResultSet row) throws SQLException {
        String reason = row.getString("unavailable_reason");
        return new ControlRunSummary(row.getObject("id", UUID.class), definition(row),
                JdbcAuditPeriodVersions.periodOf(row).orElse(null), ControlOutcome.valueOf(row.getString("outcome")),
                reason == null ? null : UnavailableReason.valueOf(reason),
                new RunCounts(row.getInt("population_size"), row.getInt("findings"),
                        row.getInt("accepted_findings")),
                new RunCounts(row.getInt("population_before_period"), row.getInt("findings_before"),
                        row.getInt("accepted_findings_before")),
                instant(row, "started_at"), instant(row, "finished_at"));
    }

    private static ControlDefinition definition(ResultSet row) throws SQLException {
        return new ControlDefinition(new ControlId(row.getString(CONTROL_ID)), row.getInt("control_version"),
                row.getString("basis"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getTimestamp(column).toInstant();
    }
}
