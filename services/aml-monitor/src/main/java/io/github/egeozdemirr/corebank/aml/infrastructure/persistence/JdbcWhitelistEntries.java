package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.WhitelistEntries;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The sanctions whitelist (V7); the database allows only the changes the domain makes. */
@Repository
class JdbcWhitelistEntries implements WhitelistEntries {

    private static final String FIND =
            "SELECT " + WhitelistRow.COLUMNS + " FROM sanctions_whitelist WHERE entry_id = :entryId";
    private static final String FIND_FOR_CHANGE = FIND + " FOR UPDATE";
    private static final String FIND_BY_STATUS = "SELECT " + WhitelistRow.COLUMNS + """

             FROM sanctions_whitelist WHERE status = :status
             ORDER BY proposed_at, entry_id LIMIT :limit OFFSET :offset""";
    private static final String COUNT_BY_STATUS = "SELECT count(*) FROM sanctions_whitelist WHERE status = :status";
    private static final String FIND_IN_FORCE = "SELECT " + WhitelistRow.COLUMNS + """

             FROM sanctions_whitelist WHERE status = 'APPROVED' AND ends_at > :now
             ORDER BY decided_at, entry_id""";
    private static final String UPDATE = """
            UPDATE sanctions_whitelist
               SET status = :status, decided_by = :decidedBy, decided_at = :decidedAt, revoked_by = :revokedBy,
                   revoked_at = :revokedAt, ends_at = :endsAt
             WHERE entry_id = :entryId""";

    private final JdbcClient jdbc;

    JdbcWhitelistEntries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<WhitelistEntry> find(WhitelistEntryId id) {
        return find(FIND, id);
    }

    @Override
    public Optional<WhitelistEntry> findForChange(WhitelistEntryId id) {
        return find(FIND_FOR_CHANGE, id);
    }

    @Override
    public void update(WhitelistEntry entry) {
        jdbc.sql(UPDATE)
                .param("entryId", entry.id().value())
                .param("status", entry.status().name())
                .param("decidedBy", staff(entry.decided()), Types.VARCHAR)
                .param("decidedAt", timestamp(entry.decided().map(StaffAction::at)), Types.TIMESTAMP)
                .param("revokedBy", staff(entry.revoked()), Types.VARCHAR)
                .param("revokedAt", timestamp(entry.revoked().map(StaffAction::at)), Types.TIMESTAMP)
                .param("endsAt", timestamp(entry.endsAt()), Types.TIMESTAMP)
                .update();
    }

    @Override
    public List<WhitelistEntry> withStatus(WhitelistStatus status, PageQuery page) {
        return jdbc.sql(FIND_BY_STATUS)
                .param("status", status.name())
                .param("limit", page.size())
                .param("offset", page.offset())
                .query(WhitelistRow::read).list();
    }

    @Override
    public long countWithStatus(WhitelistStatus status) {
        return jdbc.sql(COUNT_BY_STATUS).param("status", status.name()).query(Long.class).single();
    }

    @Override
    public List<WhitelistEntry> inForce(Instant now) {
        return jdbc.sql(FIND_IN_FORCE).param("now", Timestamp.from(now)).query(WhitelistRow::read).list();
    }

    private Optional<WhitelistEntry> find(String query, WhitelistEntryId id) {
        return jdbc.sql(query).param("entryId", id.value()).query(WhitelistRow::read).optional();
    }

    private static String staff(Optional<StaffAction> action) {
        return action.map(done -> done.by().value()).orElse(null);
    }

    private static Timestamp timestamp(Optional<Instant> when) {
        return when.map(Timestamp::from).orElse(null);
    }
}
