package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.evidence.KeySafe;
import io.github.egeozdemirr.corebank.evidence.PackKey;
import io.github.egeozdemirr.corebank.itgc.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.itgc.infrastructure.crypto.ProtectedColumn;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The table itgc_evidence_key (V13): each key encrypted with ITGC_PII_KEYS for exactly its pack. The database lets a
 * key go only once its pack is old enough.
 */
@Repository
class JdbcEvidenceKeys implements EvidenceKeys {

    private static final String PACK_ID = "packId";

    private final JdbcClient jdbc;
    private final KeySafe safe;

    JdbcEvidenceKeys(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.safe = new KeySafe(cipher);
    }

    @Override
    public EvidenceKey generate() {
        return new EvidenceKey(PackKey.random().hex());
    }

    @Override
    public void add(UUID packId, EvidenceKey key) {
        jdbc.sql("INSERT INTO itgc_evidence_key (pack_id, encrypted_key) VALUES (:packId, :encryptedKey)")
                .param(PACK_ID, packId)
                .param("encryptedKey", safe.sealed(new PackKey(key.hex()), ProtectedColumn.EVIDENCE_KEY, packId),
                        Types.BINARY)
                .update();
    }

    @Override
    public Optional<EvidenceKey> keyOf(UUID packId) {
        return jdbc.sql("SELECT encrypted_key FROM itgc_evidence_key WHERE pack_id = :packId").param(PACK_ID, packId)
                .query(byte[].class).optional()
                .map(sealed -> new EvidenceKey(safe.opened(sealed, ProtectedColumn.EVIDENCE_KEY, packId).hex()));
    }

    @Override
    public List<KeyDestruction> destroyOfPacksMadeUntil(Instant madeUntil, Instant now, int limit) {
        return jdbc.sql("""
                        DELETE FROM itgc_evidence_key destroyed
                         USING itgc_evidence_pack pack
                         WHERE pack.id = destroyed.pack_id
                           AND destroyed.pack_id IN (
                               SELECT kept.pack_id
                                 FROM itgc_evidence_key kept
                                 JOIN itgc_evidence_pack due ON due.id = kept.pack_id
                                WHERE due.created_at <= :madeUntil
                                ORDER BY due.created_at LIMIT :limit FOR UPDATE OF kept SKIP LOCKED)
                        RETURNING pack.id, pack.created_at""")
                .param("madeUntil", Timestamp.from(madeUntil))
                .param("limit", limit)
                .query((row, number) -> new KeyDestruction(row.getObject("id", UUID.class),
                        row.getTimestamp("created_at").toInstant(), now)).list();
    }
}
