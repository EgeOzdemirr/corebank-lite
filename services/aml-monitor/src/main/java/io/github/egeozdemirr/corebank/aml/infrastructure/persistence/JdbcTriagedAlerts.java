package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.Page;
import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.TriagedAlerts;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.AlertStatus;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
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
    private static final String OF_CASE = " WHERE joined.case_id = :caseId ORDER BY alert.detected_at, alert.alert_id";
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
    private static final String NEW =
            " joined.alert_id IS NULL AND (dismissal.alert_id IS NULL OR dismissal.verdict = 'OVERTURNED')";
    private static final String DISMISSED =
            " dismissal.alert_id IS NOT NULL AND dismissal.verdict IS DISTINCT FROM 'OVERTURNED'";
    private static final String IN_CASE = " joined.alert_id IS NOT NULL";
    private static final String TO_REVIEW = " dismissal.sampled AND dismissal.verdict IS NULL";
    private static final String SELECT_WHERE = TriagedAlertRow.SELECT + " WHERE";
    private static final Map<AlertStatus, Listing> LISTINGS = Map.of(
            AlertStatus.NEW, new Listing(SELECT_WHERE + NEW + DETECTED_FIRST, COUNT + NEW),
            AlertStatus.DISMISSED, new Listing(SELECT_WHERE + DISMISSED + DETECTED_FIRST, COUNT + DISMISSED),
            AlertStatus.IN_CASE, new Listing(SELECT_WHERE + IN_CASE + DETECTED_FIRST, COUNT + IN_CASE));
    private static final String OF_HOLDER = """
             AND alert.account_id IN (
                 SELECT CAST(:accountId AS uuid)
                 UNION ALL
                 SELECT other.account_id FROM aml_account own
                   JOIN aml_account other ON other.customer_id = own.customer_id
                  WHERE own.account_id = :accountId)""";
    private static final String UNDECIDED_OF_HOLDER = SELECT_WHERE + NEW + OF_HOLDER + DETECTED_FIRST;
    private static final String COUNT_UNDECIDED_OF_HOLDER = COUNT + NEW + OF_HOLDER;
    private static final Listing AWAITING_REVIEW =
            new Listing(SELECT_WHERE + TO_REVIEW + DISMISSED_FIRST, COUNT + TO_REVIEW);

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
    public List<TriagedAlert> examinedIn(CaseId id) {
        return jdbc.sql(TriagedAlertRow.SELECT + OF_CASE).param("caseId", id.value()).query(TriagedAlertRow::read)
                .list();
    }

    @Override
    public Page<TriagedAlert> undecidedOfHolderOf(AccountId account, PageQuery page) {
        List<TriagedAlert> alerts = jdbc.sql(UNDECIDED_OF_HOLDER)
                .param("accountId", account.value())
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(TriagedAlertRow::read).list();
        return new Page<>(alerts, page, jdbc.sql(COUNT_UNDECIDED_OF_HOLDER).param("accountId", account.value())
                .query(Long.class).single());
    }

    @Override
    public Page<TriagedAlert> withStatus(AlertStatus status, PageQuery page) {
        return page(LISTINGS.get(status), page);
    }

    @Override
    public Page<TriagedAlert> awaitingReview(PageQuery page) {
        return page(AWAITING_REVIEW, page);
    }

    private Page<TriagedAlert> page(Listing listing, PageQuery page) {
        List<TriagedAlert> alerts = jdbc.sql(listing.page())
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(TriagedAlertRow::read).list();
        return new Page<>(alerts, page, jdbc.sql(listing.count()).query(Long.class).single());
    }

    /** The two fixed statements of one list: a page of it, and how many alerts it has. */
    private record Listing(String page, String count) {
    }
}
