package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.Page;
import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.TriagedAlerts;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Alerts with their dismissal or case (V9). An alert's status is a condition on the decisions, never a column. */
@Repository
class JdbcTriagedAlerts implements TriagedAlerts {

    private static final String ONE = " WHERE alert.alert_id = :alertId";
    private static final String LOCK = "SELECT 1 FROM aml_alert WHERE alert_id = :alertId FOR UPDATE";
    private static final String COUNT = """
            SELECT count(*) FROM aml_alert alert
              LEFT JOIN aml_alert_dismissal dismissal ON dismissal.alert_id = alert.alert_id
              LEFT JOIN aml_case_alert joined ON joined.alert_id = alert.alert_id
             WHERE """;
    private static final String DETECTED_FIRST =
            " ORDER BY alert.detected_at, alert.alert_id LIMIT :limit OFFSET :offset";
    private static final String DISMISSED_FIRST =
            " ORDER BY dismissal.dismissed_at, alert.alert_id LIMIT :limit OFFSET :offset";
    private static final String AWAITING_REVIEW = " dismissal.sampled AND dismissal.verdict IS NULL";
    private static final Map<AlertStatus, String> CONDITIONS = Map.of(
            AlertStatus.NEW,
            " joined.alert_id IS NULL AND (dismissal.alert_id IS NULL OR dismissal.verdict = 'OVERTURNED')",
            AlertStatus.DISMISSED,
            " dismissal.alert_id IS NOT NULL AND dismissal.verdict IS DISTINCT FROM 'OVERTURNED'",
            AlertStatus.IN_CASE,
            " joined.alert_id IS NOT NULL");

    private final JdbcClient jdbc;

    JdbcTriagedAlerts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<TriagedAlert> find(AlertId id) {
        return jdbc.sql(TriagedAlertRow.SELECT + ONE).param("alertId", id.value()).query(TriagedAlertRow::read)
                .optional();
    }

    /** Locks first and reads then: a joined row read while waiting for the lock would show the decisions of before. */
    @Override
    public Optional<TriagedAlert> findForChange(AlertId id) {
        return jdbc.sql(LOCK).param("alertId", id.value()).query(Integer.class).optional().flatMap(locked -> find(id));
    }

    @Override
    public Page<TriagedAlert> withStatus(AlertStatus status, PageQuery page) {
        return page(CONDITIONS.get(status), DETECTED_FIRST, page);
    }

    @Override
    public Page<TriagedAlert> awaitingReview(PageQuery page) {
        return page(AWAITING_REVIEW, DISMISSED_FIRST, page);
    }

    private Page<TriagedAlert> page(String condition, String order, PageQuery page) {
        List<TriagedAlert> alerts = jdbc.sql(TriagedAlertRow.SELECT + " WHERE" + condition + order)
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(TriagedAlertRow::read).list();
        return new Page<>(alerts, page, jdbc.sql(COUNT + condition).query(Long.class).single());
    }
}
