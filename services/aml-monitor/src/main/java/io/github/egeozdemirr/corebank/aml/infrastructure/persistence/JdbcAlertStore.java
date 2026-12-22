package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.AlertStore;
import io.github.egeozdemirr.corebank.aml.application.SanctionsMatches;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The alert tables (V2__alerts.sql); the database refuses to change or remove a row. */
@Repository
class JdbcAlertStore implements AlertStore, SanctionsMatches {

    private static final String ADD_ALERT = """
            INSERT INTO aml_alert (alert_id, raised_by_event_id, rule_id, rule_version, parameter_digest, account_id,
                                   window_from, window_until, transfer_count, total_amount, threshold_amount, currency,
                                   score, detected_at, recorded_at)
            VALUES (:alertId, :raisedBy, :ruleId, :ruleVersion, :digest, :accountId, :windowFrom, :windowUntil,
                    :transferCount, :totalAmount, :thresholdAmount, :currency, :score, :detectedAt, :recordedAt)
            ON CONFLICT (alert_id) DO NOTHING""";
    private static final String ADD_TRIGGER =
            "INSERT INTO aml_alert_trigger (alert_id, position, event_id) VALUES (:alertId, :position, :id)";
    private static final String ADD_TRANSFER =
            "INSERT INTO aml_alert_transfer (alert_id, position, transfer_id) VALUES (:alertId, :position, :id)";

    private static final String ADD_SANCTIONS_MATCH = """
            INSERT INTO aml_alert_sanctions_match (alert_id, list_version_id, list_entry_id, similarity,
                grouping_key)
            VALUES (:alertId, :listVersionId, :listEntryId, :similarity, :groupingKey)
            """;

    private final JdbcClient jdbc;

    JdbcAlertStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean addIfAbsent(Alert alert, EventId raisedBy, Instant recordedAt) {
        boolean added = jdbc.sql(ADD_ALERT)
                .param("alertId", alert.alertId().value())
                .param("raisedBy", raisedBy.value())
                .param("ruleId", alert.rule().ruleId().value())
                .param("ruleVersion", alert.rule().version().number())
                .param("digest", alert.parameterDigest().hex())
                .param("accountId", alert.accountId().value())
                .param("windowFrom", Timestamp.from(alert.window().from()))
                .param("windowUntil", Timestamp.from(alert.window().until()))
                .param("transferCount", alert.transferCount())
                .param("totalAmount", alert.totalAmount().amount())
                .param("thresholdAmount", alert.thresholdAmount().amount())
                .param("currency", alert.totalAmount().currency().getCurrencyCode())
                .param("score", alert.score().value())
                .param("detectedAt", Timestamp.from(alert.detectedAt()))
                .param("recordedAt", Timestamp.from(recordedAt))
                .update() > 0;
        if (added) {
            addInOrder(ADD_TRIGGER, alert, alert.triggeringEvents().stream().map(EventId::value).toList());
            addInOrder(ADD_TRANSFER, alert, alert.transfers().stream().map(TransferId::value).toList());
        }
        return added;
    }

    private void addInOrder(String insert, Alert alert, List<UUID> identifiers) {
        for (int position = 0; position < identifiers.size(); position++) {
            jdbc.sql(insert)
                    .param("alertId", alert.alertId().value())
                    .param("position", position)
                    .param("id", identifiers.get(position))
                    .update();
        }
    }

    @Override
    public void add(SanctionsAlert sanctionsAlert) {
        SanctionsMatch match = sanctionsAlert.match();
        jdbc.sql(ADD_SANCTIONS_MATCH)
                .param("alertId", sanctionsAlert.alert().alertId().value())
                .param("listVersionId", match.listVersion().value())
                .param("listEntryId", match.entry().value())
                .param("similarity", match.similarity().value())
                .param("groupingKey", sanctionsAlert.groupingKey().toString())
                .update();
    }
}
