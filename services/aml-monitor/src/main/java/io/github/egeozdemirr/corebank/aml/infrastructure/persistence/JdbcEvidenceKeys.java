package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.evidence.KeySafe;
import io.github.egeozdemirr.corebank.evidence.PackKey;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The tables aml_evidence_key (V13, the parties' keys) and aml_evidence_notes_key (V15): each key encrypted with
 * AML_PII_KEYS for exactly this case and part. The database lets a key go only once its case's closure says so.
 */
@Repository
class JdbcEvidenceKeys implements EvidenceKeys {

    private static final String ADD_NOTES_KEY =
            "INSERT INTO aml_evidence_notes_key (case_id, encrypted_key) VALUES (:caseId, :encryptedKey)";
    private static final String ADD_PARTIES_KEY =
            "INSERT INTO aml_evidence_key (case_id, encrypted_key) VALUES (:caseId, :encryptedKey)";
    private static final String FIND_NOTES_KEY =
            "SELECT encrypted_key FROM aml_evidence_notes_key WHERE case_id = :caseId";
    private static final String FIND_PARTIES_KEY =
            "SELECT encrypted_key FROM aml_evidence_key WHERE case_id = :caseId";
    private static final String DESTROY_DUE_NOTES_KEYS = """
            DELETE FROM aml_evidence_notes_key destroyed
             USING aml_case closed
             WHERE closed.case_id = destroyed.case_id
               AND destroyed.case_id IN (
                   SELECT kept.case_id
                     FROM aml_evidence_notes_key kept
                     JOIN aml_case due ON due.case_id = kept.case_id
                    WHERE due.closed_at <= :closedBefore
                    ORDER BY due.closed_at LIMIT :limit FOR UPDATE OF kept SKIP LOCKED)
            RETURNING closed.case_id, closed.account_id, closed.proposed_outcome, closed.closed_at""";
    private static final String DESTROY_DUE_PARTIES_KEYS = """
            DELETE FROM aml_evidence_key destroyed
             USING aml_case closed
             WHERE closed.case_id = destroyed.case_id
               AND destroyed.case_id IN (
                   SELECT kept.case_id
                     FROM aml_evidence_key kept
                     JOIN aml_case due ON due.case_id = kept.case_id
                    WHERE due.closed_at <= CASE due.proposed_outcome
                                               WHEN 'FALSE_POSITIVE' THEN CAST(:falsePositivesBefore AS timestamptz)
                                               WHEN 'TRUE_POSITIVE_NO_REPORT' THEN CAST(:noReportsBefore AS timestamptz)
                                               WHEN 'STR_DRAFTED' THEN CAST(:reportsBefore AS timestamptz)
                                           END
                    ORDER BY due.closed_at LIMIT :limit FOR UPDATE OF kept SKIP LOCKED)
            RETURNING closed.case_id, closed.account_id, closed.proposed_outcome, closed.closed_at""";
    private static final String CASE_ID = "caseId";

    private static final String LIMIT = "limit";

    private final JdbcClient jdbc;
    private final KeySafe safe;

    JdbcEvidenceKeys(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.safe = new KeySafe(cipher);
    }

    @Override
    public PackKeys generate() {
        return new PackKeys(new EvidenceKey(PackKey.random().hex()), new EvidenceKey(PackKey.random().hex()));
    }

    @Override
    public void add(CaseId id, PackKeys keys) {
        add(ADD_NOTES_KEY, id, keys.notes(), EvidencePart.NOTES);
        add(ADD_PARTIES_KEY, id, keys.parties(), EvidencePart.PARTIES);
    }

    @Override
    public Optional<EvidenceKey> keyOf(CaseId id, EvidencePart part) {
        String query = switch (part) {
            case NOTES -> FIND_NOTES_KEY;
            case PARTIES -> FIND_PARTIES_KEY;
        };
        return jdbc.sql(query).param(CASE_ID, id.value()).query(byte[].class).optional()
                .map(encrypted -> new EvidenceKey(safe.opened(encrypted, columnOf(part), id.value()).hex()));
    }

    @Override
    public List<KeyDestruction> destroyDueOfParties(PartyRetention retention, Instant now, int limit) {
        return jdbc.sql(DESTROY_DUE_PARTIES_KEYS)
                .param("falsePositivesBefore", closedBefore(retention, ClosureOutcome.FALSE_POSITIVE, now))
                .param("noReportsBefore", closedBefore(retention, ClosureOutcome.TRUE_POSITIVE_NO_REPORT, now))
                .param("reportsBefore", closedBefore(retention, ClosureOutcome.STR_DRAFTED, now))
                .param(LIMIT, limit)
                .query((row, number) -> destruction(row, EvidencePart.PARTIES, now)).list();
    }

    @Override
    public List<KeyDestruction> destroyDueOfNotes(RecordRetention retention, Instant now, int limit) {
        return jdbc.sql(DESTROY_DUE_NOTES_KEYS)
                .param("closedBefore", Timestamp.from(retention.decidedBefore(now)))
                .param(LIMIT, limit)
                .query((row, number) -> destruction(row, EvidencePart.NOTES, now)).list();
    }

    private void add(String statement, CaseId id, EvidenceKey key, EvidencePart part) {
        jdbc.sql(statement)
                .param(CASE_ID, id.value())
                .param("encryptedKey", safe.sealed(new PackKey(key.hex()), columnOf(part), id.value()), Types.BINARY)
                .update();
    }

    /** Part of what a ciphertext is bound to, so that one part's key is never taken for the other's. */
    private static ProtectedColumn columnOf(EvidencePart part) {
        return switch (part) {
            case NOTES -> ProtectedColumn.EVIDENCE_NOTES_KEY;
            case PARTIES -> ProtectedColumn.EVIDENCE_PARTIES_KEY;
        };
    }

    private static KeyDestruction destruction(ResultSet row, EvidencePart part, Instant now) throws SQLException {
        return new KeyDestruction(new CaseId(row.getObject("case_id", UUID.class)),
                new AccountId(row.getObject("account_id", UUID.class)), part,
                ClosureOutcome.valueOf(row.getString("proposed_outcome")), Rows.instant(row, "closed_at"), now);
    }

    private static Timestamp closedBefore(PartyRetention retention, ClosureOutcome outcome, Instant now) {
        return Timestamp.from(now.minus(retention.after(outcome)));
    }
}
