package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.RunHistory;
import io.github.egeozdemirr.corebank.itgc.domain.control.Conclusion;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.control.RunSpan;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The controls' runs as times only. */
@Repository
class JdbcRunHistory implements RunHistory {

    private final JdbcClient jdbc;

    JdbcRunHistory(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<RunSpan> of(ControlId control) {
        Objects.requireNonNull(control, "control");
        return jdbc.sql("""
                        SELECT started_at, finished_at, outcome, unavailable_reason, population_size
                        FROM itgc_control_run
                        WHERE control_id = :controlId ORDER BY started_at, finished_at""")
                .param("controlId", control.value())
                .query((row, rowNumber) -> new RunSpan(row.getTimestamp("started_at").toInstant(),
                        row.getTimestamp("finished_at").toInstant(), conclusion(row)))
                .list();
    }

    private static Conclusion conclusion(ResultSet row) throws SQLException {
        String reason = row.getString("unavailable_reason");
        return Conclusion.of(ControlOutcome.valueOf(row.getString("outcome")),
                reason == null ? null : UnavailableReason.valueOf(reason), row.getInt("population_size"));
    }
}
