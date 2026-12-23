package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.Cases;
import io.github.egeozdemirr.corebank.aml.application.Page;
import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseAction;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStepId;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureProposal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReturnReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads cases and their steps (V9); {@link JdbcCaseRecord} writes them. */
@Repository
class JdbcCases implements Cases {

    /**
     * Who worked on the case comes from its steps, so that nobody who once had it decides on its closure; so does the
     * latest step a person took, which a decision has to be about.
     */
    private static final String SELECT = """
            SELECT case_id, account_id,
                   (SELECT holder.customer_id FROM aml_account holder
                     WHERE holder.account_id = aml_case.account_id) AS customer_id,
                   status, version,
                   (SELECT max(step.number) FROM aml_case_step step
                     WHERE step.case_id = aml_case.case_id AND step.action IN (:staffSteps)) AS last_staff_step,
                   opened_by, opened_at, assigned_to, proposed_outcome,
                   proposed_reason, proposed_by, proposed_at, closed_by, closed_at,
                   ARRAY(SELECT DISTINCT step.actor FROM aml_case_step step
                          WHERE step.case_id = aml_case.case_id AND step.action IN (:analystWork)) AS analysts
              FROM aml_case
            """;
    private static final List<String> ANALYST_WORK = Arrays.stream(CaseAction.values())
            .filter(CaseAction::isAnalystWork).map(CaseAction::name).toList();
    private static final List<String> STAFF_STEPS = Arrays.stream(CaseAction.values())
            .filter(CaseAction::isTakenByStaff).map(CaseAction::name).toList();
    private static final String LOCK = "SELECT 1 FROM aml_case WHERE case_id = :caseId FOR UPDATE";
    private static final String STEPS = """
            SELECT step_id, number, action, actor, occurred_at, reason_code,
                   ARRAY(SELECT joined.alert_id FROM aml_case_alert joined JOIN aml_alert alert USING (alert_id)
                          WHERE joined.step_id = step.step_id ORDER BY alert.detected_at, alert_id) AS alerts
              FROM aml_case_step step WHERE case_id = :caseId ORDER BY number""";

    private final JdbcClient jdbc;

    JdbcCases(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<AmlCase> find(CaseId id) {
        return jdbc.sql(SELECT + " WHERE case_id = :caseId")
                .param("analystWork", ANALYST_WORK).param("staffSteps", STAFF_STEPS).param("caseId", id.value())
                .query((row, number) -> read(row)).optional();
    }

    /** Locks first and reads then: who worked on the case, read while waiting for the lock, would be out of date. */
    @Override
    public Optional<AmlCase> findForChange(CaseId id) {
        return jdbc.sql(LOCK).param("caseId", id.value()).query(Integer.class).optional().flatMap(locked -> find(id));
    }

    @Override
    public Page<AmlCase> withStatus(CaseStatus status, PageQuery page) {
        List<AmlCase> cases = jdbc.sql(SELECT
                        + " WHERE status = :status ORDER BY opened_at, case_id LIMIT :limit OFFSET :offset")
                .param("analystWork", ANALYST_WORK).param("staffSteps", STAFF_STEPS).param("status", status.name())
                .param("limit", page.size()).param("offset", page.offset())
                .query((row, number) -> read(row)).list();
        return new Page<>(cases, page, jdbc.sql("SELECT count(*) FROM aml_case WHERE status = :status")
                .param("status", status.name()).query(Long.class).single());
    }

    @Override
    public List<CaseStep> stepsOf(CaseId id) {
        return jdbc.sql(STEPS).param("caseId", id.value()).query((row, number) -> readStep(row)).list();
    }

    private static AmlCase read(ResultSet row) throws SQLException {
        Set<StaffId> analysts = Arrays.stream((String[]) row.getArray("analysts").getArray()).map(StaffId::new)
                .collect(Collectors.toUnmodifiableSet());
        return new AmlCase(new CaseId(row.getObject("case_id", UUID.class)),
                new AccountId(row.getObject("account_id", UUID.class)), Rows.customer(row),
                CaseStatus.valueOf(row.getString("status")), row.getInt("version"), row.getInt("last_staff_step"),
                Rows.staffAction(row, "opened_by", "opened_at").orElseThrow(), analysts,
                Optional.ofNullable(row.getString("assigned_to")).map(StaffId::new), proposal(row),
                Rows.staffAction(row, "closed_by", "closed_at"));
    }

    private static Optional<ClosureProposal> proposal(ResultSet row) throws SQLException {
        String outcome = row.getString("proposed_outcome");
        String reason = row.getString("proposed_reason");
        return Rows.staffAction(row, "proposed_by", "proposed_at").map(proposed -> new ClosureProposal(
                ClosureOutcome.valueOf(outcome), ClosureReason.valueOf(reason), proposed));
    }

    private static CaseStep readStep(ResultSet row) throws SQLException {
        CaseAction action = CaseAction.valueOf(row.getString("action"));
        return new CaseStep(new CaseStepId(row.getObject("step_id", UUID.class)), row.getInt("number"), action,
                new ActorId(row.getString("actor")), Rows.instant(row, "occurred_at"),
                Rows.ids(row, "alerts").stream().map(AlertId::new).toList(),
                Optional.ofNullable(row.getString("reason_code")).map(code -> reason(action, code)));
    }

    private static CaseReason reason(CaseAction action, String code) {
        return action == CaseAction.CLOSURE_RETURNED ? ReturnReason.valueOf(code) : ClosureReason.valueOf(code);
    }
}
