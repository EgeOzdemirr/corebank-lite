package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.WhitelistNotes;
import io.github.egeozdemirr.corebank.aml.application.WhitelistProposals;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistConflictException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.infrastructure.crypto.ProtectedColumn;
import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Proposals with their notes (V7, ADR-0030): the only place a note is encrypted and decrypted. The ciphertext is bound
 * to the entry's id, so a note cannot be moved to another entry.
 */
@Repository
class JdbcWhitelistNotes implements WhitelistProposals, WhitelistNotes {

    private static final String HAS_OPEN_ENTRY = """
            SELECT EXISTS (SELECT 1 FROM sanctions_whitelist
                            WHERE account_id = :accountId AND list_source = :listSource
                              AND list_entry_id = :listEntryId
                              AND (status = 'PROPOSED' OR (status = 'APPROVED' AND ends_at > :now)))""";
    private static final String ADD = """
            INSERT INTO sanctions_whitelist (entry_id, account_id, list_source, list_entry_id, list_version_id,
                                             list_entry_digest, alert_id, reason_code, note, validity_days, status,
                                             proposed_by, proposed_at)
            VALUES (:entryId, :accountId, :listSource, :listEntryId, :listVersionId, :digest, :alertId, :reason,
                    :note, :validityDays, :status, :proposedBy, :proposedAt)""";
    private static final String FIND_NOTE =
            "SELECT note FROM sanctions_whitelist WHERE entry_id = :entryId AND note IS NOT NULL";
    private static final String ERASE = """
            UPDATE sanctions_whitelist SET note = NULL, note_erased_at = :erasedAt
             WHERE entry_id IN (SELECT entry_id FROM sanctions_whitelist
                                 WHERE note IS NOT NULL AND ends_at <= :endedBy
                                 ORDER BY ends_at LIMIT :limit FOR UPDATE SKIP LOCKED)""";

    private final JdbcClient jdbc;
    private final FieldCipher cipher;

    JdbcWhitelistNotes(JdbcClient jdbc, FieldCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    @Override
    public boolean hasOpenEntry(MatchGroupingKey match, Instant now) {
        return jdbc.sql(HAS_OPEN_ENTRY)
                .param("accountId", match.account().value())
                .param("listSource", match.source().name())
                .param("listEntryId", match.entry().value())
                .param("now", Timestamp.from(now))
                .query(Boolean.class).single();
    }

    @Override
    public void add(WhitelistEntry proposal, JustificationNote note) {
        WhitelistSubject subject = proposal.subject();
        try {
            jdbc.sql(ADD)
                    .param("entryId", proposal.id().value())
                    .param("accountId", subject.match().account().value())
                    .param("listSource", subject.match().source().name())
                    .param("listEntryId", subject.match().entry().value())
                    .param("listVersionId", subject.listVersion().value())
                    .param("digest", subject.listedEntry().hex())
                    .param("alertId", subject.alert().value())
                    .param("reason", proposal.reason().name())
                    .param("note", cipher.encrypt(note.value(), ProtectedColumn.WHITELIST_NOTE,
                            proposal.id().value()))
                    .param("validityDays", proposal.validity().days())
                    .param("status", proposal.status().name())
                    .param("proposedBy", proposal.proposed().by().value())
                    .param("proposedAt", Timestamp.from(proposal.proposed().at()))
                    .update();
        } catch (DuplicateKeyException anotherProposal) {
            WhitelistConflictException conflict = WhitelistConflictException.alreadyOpen();
            conflict.initCause(anotherProposal);
            throw conflict;
        }
    }

    @Override
    public Optional<JustificationNote> findNote(WhitelistEntryId id) {
        return jdbc.sql(FIND_NOTE).param("entryId", id.value()).query(byte[].class).optional()
                .map(note -> JustificationNote.stored(
                        cipher.decrypt(note, ProtectedColumn.WHITELIST_NOTE, id.value())));
    }

    @Override
    public int erase(Instant endedBy, Instant erasedAt, int limit) {
        return jdbc.sql(ERASE)
                .param("endedBy", Timestamp.from(endedBy))
                .param("erasedAt", Timestamp.from(erasedAt))
                .param("limit", limit)
                .update();
    }
}
