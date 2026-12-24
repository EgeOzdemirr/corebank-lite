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
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The control runs with their findings and samples; the database refuses to change or remove a row (V2). */
@Repository
class JdbcControlRuns implements ControlRuns {

    private static final TypeReference<Map<String, String>> FACTS = new TypeReference<>() {
    };
    private static final String RUN_ID = "runId";
    private static final String CONTROL_ID = "control_id";

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;

    JdbcControlRuns(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void add(ControlRun run) {
        switch (run.result()) {
            case Concluded concluded -> {
                insert(run, null, concluded.populationSize(), concluded.populationSha256(),
                        concluded.sample().seed());
                addFindings(run.id(), concluded.findings());
                addSample(run.id(), concluded.sample().items());
            }
            case SourceUnavailable unavailable -> insert(run, unavailable.reason(), 0, null, null);
        }
    }

    private void insert(ControlRun run, UnavailableReason reason, int populationSize, String populationSha256,
                        String sampleSeed) {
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
                .param("reason", reason == null ? null : reason.name())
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

    private void addSample(UUID runId, List<ExaminedItem> items) {
        for (int line = 0; line < items.size(); line++) {
            ExaminedItem item = items.get(line);
            jdbc.sql("""
                            INSERT INTO itgc_sample (run_id, line_number, subject_id, subject_name, facts)
                            VALUES (:runId, :line, :subjectId, :subjectName, CAST(:facts AS jsonb))""")
                    .param(RUN_ID, runId)
                    .param("line", line + 1)
                    .param("subjectId", item.subject().id())
                    .param("subjectName", item.subject().name())
                    .param("facts", jsonMapper.writeValueAsString(item.facts()))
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
        String reason = row.getString("unavailable_reason");
        if (reason != null) {
            return new SourceUnavailable(UnavailableReason.valueOf(reason));
        }
        return new Concluded(row.getInt("population_size"), row.getString("population_sha256"),
                new Sample(row.getString("sample_seed"), sampleOf(id)), findingsOf(id));
    }

    private List<Finding> findingsOf(UUID runId) {
        return jdbc.sql("SELECT * FROM itgc_finding WHERE run_id = :runId ORDER BY line_number")
                .param(RUN_ID, runId)
                .query((row, rowNumber) -> finding(row))
                .list();
    }

    private List<ExaminedItem> sampleOf(UUID runId) {
        return jdbc.sql("SELECT * FROM itgc_sample WHERE run_id = :runId ORDER BY line_number")
                .param(RUN_ID, runId)
                .query((row, rowNumber) -> new ExaminedItem(subject(row),
                        jsonMapper.readValue(row.getString("facts"), FACTS)))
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

    /** A finding is open if the control's latest run with a verdict has it; runs without one are left out. */
    @Override
    public List<TrackedFinding> trackedFindings() {
        return jdbc.sql("""
                        WITH latest_verdict AS (
                            SELECT DISTINCT ON (control_id) control_id, id
                            FROM itgc_control_run
                            WHERE outcome <> 'SOURCE_UNAVAILABLE'
                            ORDER BY control_id, finished_at DESC, id)
                        SELECT r.control_id, f.code, f.subject_id, f.matter,
                               (array_agg(f.subject_name ORDER BY r.finished_at DESC))[1] AS subject_name,
                               bool_or(r.id = v.id) AS is_open,
                               min(r.finished_at) AS first_found_at, max(r.finished_at) AS last_found_at
                        FROM itgc_finding f
                        JOIN itgc_control_run r ON r.id = f.run_id
                        JOIN latest_verdict v ON v.control_id = r.control_id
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
