package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.FindingState;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.AcceptedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.BeforePeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The findings of the runs, which risk acceptance covered them, and their way from run to run. */
@Component
class JdbcFindings {

    private static final String RUN_ID = "runId";
    private static final String ACCEPTANCE_ID = "acceptanceId";
    private static final String BEFORE_PERIOD = "beforePeriod";

    /**
     * Counting the runs that no longer had a finding numbers its occurrences: the runs that found it since the same
     * absence are one occurrence, and the next absence resolves it.
     */
    private static final String OCCURRENCES = """
            WITH breach AS (
                SELECT DISTINCT r.control_id, f.code, f.subject_id, f.matter
                FROM itgc_finding f
                JOIN itgc_control_run r ON r.id = f.run_id),
            answer AS (
                SELECT b.*, r.id AS run_id, r.finished_at, f.line_number, f.subject_name, f.before_period,
                       f.run_id IS NOT NULL AS is_found
                FROM breach b
                JOIN itgc_control_run r
                       ON r.control_id = b.control_id AND r.population_sha256 IS NOT NULL
                LEFT JOIN itgc_finding f
                       ON f.run_id = r.id AND f.code = b.code AND f.subject_id = b.subject_id
                      AND f.matter = b.matter
                WHERE f.run_id IS NOT NULL
                   OR NOT EXISTS (SELECT 1 FROM itgc_unavailable_test u
                                  WHERE u.run_id = r.id AND u.test IN (b.code, :wholePopulation))),
            numbered AS (
                SELECT *, count(*) FILTER (WHERE NOT is_found)
                              OVER (PARTITION BY control_id, code, subject_id, matter
                                    ORDER BY finished_at, run_id) AS absences
                FROM answer)
            SELECT n.control_id, n.code, n.subject_id, n.matter,
                   (array_agg(n.subject_name ORDER BY n.finished_at DESC)
                       FILTER (WHERE is_found))[1] AS subject_name,
                   (array_agg(n.before_period ORDER BY n.finished_at DESC)
                       FILTER (WHERE is_found))[1] AS is_before_period,
                   bool_and(is_found) AS is_open,
                   (array_agg(c.acceptance_id ORDER BY n.finished_at DESC)
                       FILTER (WHERE is_found))[1] AS acceptance_id,
                   min(n.finished_at) FILTER (WHERE is_found) AS first_found_at,
                   max(n.finished_at) FILTER (WHERE is_found) AS last_found_at,
                   min(n.finished_at) FILTER (WHERE NOT is_found) AS resolved_at
            FROM numbered n
            LEFT JOIN itgc_accepted_finding c ON c.run_id = n.run_id AND c.line_number = n.line_number
            GROUP BY n.control_id, n.code, n.subject_id, n.matter,
                     CASE WHEN is_found THEN absences ELSE absences - 1 END
            HAVING bool_or(is_found)
            ORDER BY is_before_period, is_open DESC,
                     CASE WHEN bool_and(is_found) THEN (array_agg(c.acceptance_id
                         ORDER BY n.finished_at DESC) FILTER (WHERE is_found))[1] END NULLS FIRST,
                     last_found_at DESC, n.control_id, n.code, n.subject_id, n.matter""";

    private final JdbcClient jdbc;

    JdbcFindings(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void add(UUID runId, Concluded concluded) {
        BeforePeriod earlier = concluded.beforePeriod();
        int line = 0;
        for (Finding finding : concluded.findings()) {
            line++;
            add(runId, line, finding, false, concluded.acceptanceOf(finding));
        }
        for (Finding finding : earlier.findings()) {
            line++;
            add(runId, line, finding, true, earlier.acceptanceOf(finding));
        }
    }

    private void add(UUID runId, int lineNumber, Finding finding, boolean beforePeriod,
                     Optional<String> acceptanceId) {
        jdbc.sql("""
                        INSERT INTO itgc_finding (run_id, line_number, code, subject_id, subject_name, matter,
                                                  before_period)
                        VALUES (:runId, :line, :code, :subjectId, :subjectName, :matter, :beforePeriod)""")
                .param(RUN_ID, runId)
                .param("line", lineNumber)
                .param("code", finding.code())
                .param("subjectId", finding.subject().id())
                .param("subjectName", finding.subject().name())
                .param("matter", finding.matter())
                .param(BEFORE_PERIOD, beforePeriod)
                .update();
        acceptanceId.ifPresent(acceptance -> addAcceptance(runId, lineNumber, acceptance));
    }

    private void addAcceptance(UUID runId, int lineNumber, String acceptanceId) {
        jdbc.sql("""
                        INSERT INTO itgc_accepted_finding (run_id, line_number, acceptance_id)
                        VALUES (:runId, :line, :acceptanceId)""")
                .param(RUN_ID, runId)
                .param("line", lineNumber)
                .param(ACCEPTANCE_ID, acceptanceId)
                .update();
    }

    List<Finding> of(UUID runId) {
        return findings(runId, false);
    }

    List<AcceptedFinding> acceptedOf(UUID runId) {
        return acceptedFindings(runId, false);
    }

    BeforePeriod beforePeriod(UUID runId, int populationSize) {
        return new BeforePeriod(populationSize, findings(runId, true), acceptedFindings(runId, true));
    }

    private List<Finding> findings(UUID runId, boolean beforePeriod) {
        return jdbc.sql("""
                        SELECT * FROM itgc_finding WHERE run_id = :runId AND before_period = :beforePeriod
                        ORDER BY line_number""")
                .param(RUN_ID, runId)
                .param(BEFORE_PERIOD, beforePeriod)
                .query((row, rowNumber) -> finding(row))
                .list();
    }

    private List<AcceptedFinding> acceptedFindings(UUID runId, boolean beforePeriod) {
        return jdbc.sql("""
                        SELECT f.*, c.acceptance_id FROM itgc_accepted_finding c
                        JOIN itgc_finding f ON f.run_id = c.run_id AND f.line_number = c.line_number
                        WHERE c.run_id = :runId AND f.before_period = :beforePeriod ORDER BY c.line_number""")
                .param(RUN_ID, runId)
                .param(BEFORE_PERIOD, beforePeriod)
                .query((row, rowNumber) -> new AcceptedFinding(finding(row), row.getString("acceptance_id")))
                .list();
    }

    /**
     * A finding is open until a run that had an answer to its test no longer has it; the runs without an answer say
     * nothing.
     */
    List<TrackedFinding> tracked(Set<String> acceptancesInForce) {
        return jdbc.sql(OCCURRENCES)
                .param("wholePopulation", UnavailableTest.WHOLE_POPULATION)
                .query((row, rowNumber) -> trackedFinding(row, acceptancesInForce))
                .list();
    }

    private static TrackedFinding trackedFinding(ResultSet row, Set<String> acceptancesInForce)
            throws SQLException {
        boolean open = row.getBoolean("is_open");
        String acceptanceId = row.getString("acceptance_id");
        boolean accepted = open && acceptanceId != null && acceptancesInForce.contains(acceptanceId);
        FindingState found = accepted ? FindingState.RISK_ACCEPTED : FindingState.OPEN;
        return new TrackedFinding(new ControlId(row.getString("control_id")), finding(row),
                open ? found : FindingState.RESOLVED,
                row.getBoolean("is_before_period"), accepted ? acceptanceId : null,
                instant(row, "first_found_at"), instant(row, "last_found_at"),
                open ? null : instant(row, "resolved_at"));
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
