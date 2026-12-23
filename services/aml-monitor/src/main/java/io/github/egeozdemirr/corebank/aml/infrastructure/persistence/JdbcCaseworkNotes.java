package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.CaseworkNotes;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.StepNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Decrypts the notes of dismissals and case steps (V9). */
@Repository
class JdbcCaseworkNotes implements CaseworkNotes {

    private static final String OF_DISMISSAL =
            "SELECT note FROM aml_alert_dismissal WHERE alert_id = :alertId";
    private static final String OF_CASE = """
            SELECT step_id, number, note FROM aml_case_step
             WHERE case_id = :caseId AND note IS NOT NULL
             ORDER BY number""";
    private static final String NOTE = "note";

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcCaseworkNotes(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public Optional<JustificationNote> ofDismissal(AlertId alert) {
        return jdbc.sql(OF_DISMISSAL).param("alertId", alert.value())
                .query((row, number) -> JustificationNote.stored(
                        cipher.decrypt(row.getBytes(NOTE), ProtectedColumn.DISMISSAL_NOTE, alert.value())))
                .optional();
    }

    @Override
    public List<StepNote> ofCase(CaseId id) {
        return jdbc.sql(OF_CASE).param("caseId", id.value())
                .query((row, number) -> new StepNote(row.getInt("number"), JustificationNote.stored(cipher.decrypt(
                        row.getBytes(NOTE), ProtectedColumn.CASE_STEP_NOTE, row.getObject("step_id", UUID.class)))))
                .list();
    }
}
