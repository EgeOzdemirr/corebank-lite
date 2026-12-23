package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The aml_evidence_key table (V13): each case's key, encrypted with AML_PII_KEYS for exactly this case. The database
 * lets a key go only once its case's outcome and closure say so.
 */
@Repository
class JdbcEvidenceKeys implements EvidenceKeys {

    private static final String ADD =
            "INSERT INTO aml_evidence_key (case_id, encrypted_key) VALUES (:caseId, :encryptedKey)";
    private static final String FIND = "SELECT encrypted_key FROM aml_evidence_key WHERE case_id = :caseId";
    private static final String DESTROY_DUE = """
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

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcEvidenceKeys(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public void add(CaseId id, EvidenceKey key) {
        jdbc.sql(ADD)
                .param(CASE_ID, id.value())
                .param("encryptedKey", cipher.encrypt(key.hex(), ProtectedColumn.EVIDENCE_KEY, id.value()),
                        Types.BINARY)
                .update();
    }

    @Override
    public Optional<EvidenceKey> keyOf(CaseId id) {
        return jdbc.sql(FIND).param(CASE_ID, id.value()).query(byte[].class).optional()
                .map(encrypted -> new EvidenceKey(cipher.decrypt(encrypted, ProtectedColumn.EVIDENCE_KEY,
                        id.value())));
    }

    @Override
    public List<KeyDestruction> destroyDue(PartyRetention retention, Instant now, int limit) {
        return jdbc.sql(DESTROY_DUE)
                .param("falsePositivesBefore", closedBefore(retention, ClosureOutcome.FALSE_POSITIVE, now))
                .param("noReportsBefore", closedBefore(retention, ClosureOutcome.TRUE_POSITIVE_NO_REPORT, now))
                .param("reportsBefore", closedBefore(retention, ClosureOutcome.STR_DRAFTED, now))
                .param("limit", limit)
                .query((row, number) -> new KeyDestruction(new CaseId(row.getObject("case_id", UUID.class)),
                        new AccountId(row.getObject("account_id", UUID.class)),
                        ClosureOutcome.valueOf(row.getString("proposed_outcome")),
                        Rows.instant(row, "closed_at"), now))
                .list();
    }

    private static Timestamp closedBefore(PartyRetention retention, ClosureOutcome outcome, Instant now) {
        return Timestamp.from(now.minus(retention.after(outcome)));
    }
}
