package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.CaseRecord;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Writes a case's steps (V9). A step's note is encrypted for exactly this step (ADR-0030). */
@Repository
class JdbcCaseRecord implements CaseRecord {

    private static final String ADD_CASE = """
            INSERT INTO aml_case (case_id, account_id, status, version, opened_by, opened_at)
            VALUES (:caseId, :accountId, :status, :version, :openedBy, :openedAt)""";
    private static final String UPDATE_CASE = """
            UPDATE aml_case
               SET status = :status, version = :version, assigned_to = :assignedTo, proposed_outcome = :outcome,
                   proposed_reason = :reason, proposed_by = :proposedBy, proposed_at = :proposedAt,
                   closed_by = :closedBy, closed_at = :closedAt
             WHERE case_id = :caseId""";
    private static final String ADD_STEP = """
            INSERT INTO aml_case_step (step_id, case_id, number, action, actor, occurred_at, reason_code, note)
            VALUES (:stepId, :caseId, :number, :action, :actor, :occurredAt, :reason, :note)""";
    private static final String ADD_ALERT =
            "INSERT INTO aml_case_alert (alert_id, case_id, step_id) VALUES (:alertId, :caseId, :stepId)";
    private static final String CASE_ID = "caseId";

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcCaseRecord(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public void add(CaseChange change, Optional<JustificationNote> note) {
        if (change.step().action() == CaseAction.OPENED) {
            addCase(change.after());
        } else {
            update(change.after());
        }
        addStep(change, note);
    }

    private void addCase(AmlCase opened) {
        jdbc.sql(ADD_CASE)
                .param(CASE_ID, opened.id().value())
                .param("accountId", opened.account().value())
                .param("status", opened.status().name())
                .param("version", opened.version())
                .param("openedBy", opened.opened().by().value())
                .param("openedAt", Timestamp.from(opened.opened().at()))
                .update();
    }

    private void update(AmlCase changed) {
        Optional<ClosureProposal> proposal = changed.proposal();
        Optional<StaffAction> proposed = proposal.map(ClosureProposal::proposed);
        jdbc.sql(UPDATE_CASE)
                .param(CASE_ID, changed.id().value())
                .param("status", changed.status().name())
                .param("version", changed.version())
                .param("assignedTo", changed.assignee().map(StaffId::value).orElse(null), Types.VARCHAR)
                .param("outcome", proposal.map(made -> made.outcome().name()).orElse(null), Types.VARCHAR)
                .param("reason", proposal.map(made -> made.reason().name()).orElse(null), Types.VARCHAR)
                .param("proposedBy", by(proposed), Types.VARCHAR)
                .param("proposedAt", at(proposed), Types.TIMESTAMP)
                .param("closedBy", by(changed.closed()), Types.VARCHAR)
                .param("closedAt", at(changed.closed()), Types.TIMESTAMP)
                .update();
    }

    private void addStep(CaseChange change, Optional<JustificationNote> note) {
        CaseStep step = change.step();
        UUID stepId = step.id().value();
        UUID caseId = change.after().id().value();
        jdbc.sql(ADD_STEP)
                .param("stepId", stepId)
                .param(CASE_ID, caseId)
                .param("number", step.number())
                .param("action", step.action().name())
                .param("actor", step.actor().value())
                .param("occurredAt", Timestamp.from(step.at()))
                .param("reason", step.reason().map(CaseReason::name).orElse(null), Types.VARCHAR)
                .param("note", note.map(written -> cipher.encrypt(written.value(), ProtectedColumn.CASE_STEP_NOTE,
                        stepId)).orElse(null), Types.BINARY)
                .update();
        step.alerts().forEach(alert -> jdbc.sql(ADD_ALERT)
                .param("alertId", alert.value()).param(CASE_ID, caseId).param("stepId", stepId).update());
    }

    private static String by(Optional<StaffAction> action) {
        return action.map(done -> done.by().value()).orElse(null);
    }

    private static Timestamp at(Optional<StaffAction> action) {
        return action.map(done -> Timestamp.from(done.at())).orElse(null);
    }
}
