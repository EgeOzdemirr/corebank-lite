package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.AlertTriages;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage;
import io.github.egeozdemirr.corebank.itgc.domain.retention.AlertTriage.Verdict;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The tested_alert_triage table; the database refuses to change or remove a row (V11). */
@Repository
class JdbcAlertTriages implements AlertTriages {

    private final JdbcClient jdbc;

    JdbcAlertTriages(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(AlertTriage triage) {
        jdbc.sql("""
                        INSERT INTO tested_alert_triage (event_id, alert_id, verdict, sampled,
                                                         dismissed_at, reviewed_at)
                        VALUES (:eventId, :alertId, :verdict, :sampled, :dismissedAt, :reviewedAt)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", triage.eventId())
                .param("alertId", triage.alertId())
                .param("verdict", triage.verdict().name())
                .param("sampled", triage.sampled())
                .param("dismissedAt", Timestamp.from(triage.dismissedAt()))
                .param("reviewedAt", triage.reviewedAt().map(Timestamp::from).orElse(null))
                .update();
    }

    @Override
    public List<AlertTriage> all() {
        return jdbc.sql("""
                        SELECT event_id, alert_id, verdict, sampled, dismissed_at, reviewed_at
                          FROM tested_alert_triage""")
                .query((row, rowNumber) -> triage(row)).list();
    }

    private static AlertTriage triage(ResultSet row) throws SQLException {
        return new AlertTriage(row.getObject("event_id", UUID.class), row.getObject("alert_id", UUID.class),
                Verdict.valueOf(row.getString("verdict")), row.getBoolean("sampled"),
                row.getTimestamp("dismissed_at").toInstant(),
                Optional.ofNullable(row.getTimestamp("reviewed_at")).map(Timestamp::toInstant));
    }
}
