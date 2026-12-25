package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.CaseSteps;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseOutcome;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseConclusion;
import io.github.egeozdemirr.corebank.itgc.domain.casework.CaseStep.CaseRoles;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The tested_case_step table; the database refuses to change or remove a row (V10). */
@Repository
class JdbcCaseSteps implements CaseSteps {

    private final JdbcClient jdbc;

    JdbcCaseSteps(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(CaseStep step) {
        jdbc.sql("""
                        INSERT INTO tested_case_step (event_id, case_id, step_number, action, happened_at, actor,
                                                      assigned_to, proposed_by, closed_by, outcome, reason_code)
                        VALUES (:eventId, :caseId, :number, :action, :happenedAt, :actor,
                                :assignedTo, :proposedBy, :closedBy, :outcome, :reasonCode)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", step.eventId())
                .param("caseId", step.caseId())
                .param("number", step.number())
                .param("action", step.action().name())
                .param("happenedAt", Timestamp.from(step.happenedAt()))
                .param("actor", step.actor())
                .param("assignedTo", step.roles().assignedTo().orElse(null))
                .param("proposedBy", step.roles().proposedBy().orElse(null))
                .param("closedBy", step.roles().closedBy().orElse(null))
                .param("outcome", step.conclusion().outcome().map(CaseOutcome::name).orElse(null))
                .param("reasonCode", step.reasonCode().orElse(null))
                .update();
    }

    @Override
    public List<CaseStep> all() {
        return jdbc.sql("""
                        SELECT event_id, case_id, step_number, action, happened_at, actor,
                               assigned_to, proposed_by, closed_by, outcome, reason_code
                          FROM tested_case_step""")
                .query((row, rowNumber) -> step(row)).list();
    }

    private static CaseStep step(ResultSet row) throws SQLException {
        CaseRoles roles = new CaseRoles(text(row, "assigned_to"), text(row, "proposed_by"), text(row, "closed_by"));
        CaseConclusion conclusion = new CaseConclusion(text(row, "outcome").map(CaseOutcome::valueOf),
                text(row, "reason_code"));
        return new CaseStep(row.getObject("event_id", UUID.class), row.getObject("case_id", UUID.class),
                row.getInt("step_number"), CaseAction.valueOf(row.getString("action")),
                row.getTimestamp("happened_at").toInstant(), row.getString("actor"), roles,
                conclusion);
    }

    private static Optional<String> text(ResultSet row, String column) throws SQLException {
        return Optional.ofNullable(row.getString(column));
    }
}
