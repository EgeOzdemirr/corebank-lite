package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.Dismissals;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.DismissalReview;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.sql.Timestamp;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Dismissals with their notes, encrypted for exactly this alert (V9, ADR-0030). */
@Repository
class JdbcDismissals implements Dismissals {

    private static final String ADD = """
            INSERT INTO aml_alert_dismissal (alert_id, reason_code, note, dismissed_by, dismissed_at, sampled)
            VALUES (:alertId, :reason, :note, :dismissedBy, :dismissedAt, :sampled)""";
    private static final String ADD_REVIEW = """
            UPDATE aml_alert_dismissal
               SET verdict = :verdict, reviewed_by = :reviewedBy, reviewed_at = :reviewedAt
             WHERE alert_id = :alertId""";

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcDismissals(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public void add(Dismissal dismissal, JustificationNote note) {
        UUID alertId = dismissal.alert().value();
        jdbc.sql(ADD)
                .param("alertId", alertId)
                .param("reason", dismissal.reason().name())
                .param("note", cipher.encrypt(note.value(), ProtectedColumn.DISMISSAL_NOTE, alertId))
                .param("dismissedBy", dismissal.dismissed().by().value())
                .param("dismissedAt", Timestamp.from(dismissal.dismissed().at()))
                .param("sampled", dismissal.sampled())
                .update();
    }

    @Override
    public void addReview(Dismissal reviewed) {
        DismissalReview review = reviewed.review().orElseThrow();
        jdbc.sql(ADD_REVIEW)
                .param("alertId", reviewed.alert().value())
                .param("verdict", review.verdict().name())
                .param("reviewedBy", review.reviewed().by().value())
                .param("reviewedAt", Timestamp.from(review.reviewed().at()))
                .update();
    }
}
