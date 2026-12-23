package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReview;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReviewVerdict;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;

/** Reads a stored alert and what became of it from a joined row (V2, V6, V9). */
final class TriagedAlertRow {

    static final String SELECT = """
            SELECT alert.alert_id, alert.rule_id, alert.rule_version, alert.parameter_digest, alert.account_id,
                   alert.window_from, alert.window_until, alert.transfer_count, alert.total_amount,
                   alert.threshold_amount, alert.currency, alert.score, alert.detected_at,
                   ARRAY(SELECT event_id FROM aml_alert_trigger caused
                          WHERE caused.alert_id = alert.alert_id ORDER BY position) AS triggering_events,
                   ARRAY(SELECT transfer_id FROM aml_alert_transfer moved
                          WHERE moved.alert_id = alert.alert_id ORDER BY position) AS transfers,
                   list.source, matched.list_version_id, matched.list_entry_id, matched.similarity,
                   dismissal.reason_code, dismissal.dismissed_by, dismissal.dismissed_at, dismissal.sampled,
                   dismissal.verdict, dismissal.reviewed_by, dismissal.reviewed_at, joined.case_id,
                   holder.customer_id
              FROM aml_alert alert
              LEFT JOIN aml_account holder ON holder.account_id = alert.account_id
              LEFT JOIN aml_alert_sanctions_match matched ON matched.alert_id = alert.alert_id
              LEFT JOIN sanctions_list_version list ON list.version_id = matched.list_version_id
              LEFT JOIN aml_alert_dismissal dismissal ON dismissal.alert_id = alert.alert_id
              LEFT JOIN aml_case_alert joined ON joined.alert_id = alert.alert_id
            """;

    private TriagedAlertRow() {
    }

    static TriagedAlert read(ResultSet row, int number) throws SQLException {
        Alert alert = alert(row);
        return new TriagedAlert(alert, Rows.customer(row), match(row), dismissal(row, alert),
                Optional.ofNullable(row.getObject("case_id", UUID.class)).map(CaseId::new));
    }

    private static Alert alert(ResultSet row) throws SQLException {
        Currency currency = Currency.getInstance(row.getString("currency"));
        return new Alert(new AlertId(row.getObject("alert_id", UUID.class)),
                new RuleReference(new RuleId(row.getString("rule_id")), new RuleVersion(row.getInt("rule_version"))),
                new ParameterDigest(row.getString("parameter_digest")),
                new AccountId(row.getObject("account_id", UUID.class)),
                Rows.ids(row, "triggering_events").stream().map(EventId::new).toList(),
                Rows.ids(row, "transfers").stream().map(TransferId::new).toList(),
                new DetectionWindow(Rows.instant(row, "window_from"), Rows.instant(row, "window_until")),
                row.getInt("transfer_count"), new Money(row.getBigDecimal("total_amount"), currency),
                new Money(row.getBigDecimal("threshold_amount"), currency),
                new RuleWeight(row.getBigDecimal("score")), Rows.instant(row, "detected_at"));
    }

    private static Optional<SanctionsMatch> match(ResultSet row) throws SQLException {
        String source = row.getString("source");
        if (source == null) {
            return Optional.empty();
        }
        return Optional.of(new SanctionsMatch(SanctionsSource.valueOf(source),
                new SanctionsListVersionId(row.getObject("list_version_id", UUID.class)),
                new ListEntryId(row.getString("list_entry_id")), new Similarity(row.getBigDecimal("similarity"))));
    }

    private static Optional<Dismissal> dismissal(ResultSet row, Alert alert) throws SQLException {
        Optional<StaffAction> dismissed = Rows.staffAction(row, "dismissed_by", "dismissed_at");
        if (dismissed.isEmpty()) {
            return Optional.empty();
        }
        String verdict = row.getString("verdict");
        return Optional.of(new Dismissal(alert.alertId(), alert.accountId(),
                DismissalReason.valueOf(row.getString("reason_code")), dismissed.get(), row.getBoolean("sampled"),
                Rows.staffAction(row, "reviewed_by", "reviewed_at")
                        .map(reviewed -> new DismissalReview(ReviewVerdict.valueOf(verdict), reviewed))));
    }
}
