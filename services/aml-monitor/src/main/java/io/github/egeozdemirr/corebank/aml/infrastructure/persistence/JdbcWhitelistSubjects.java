package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.WhitelistSubjects;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyType;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads what a stored sanctions alert matched (V6) and what its list version said about the entry (V4), which the
 * database keeps for good. The entry's digest is calculated by the domain from the stored names, as for the lists in
 * force, so the two can be compared.
 */
@Repository
class JdbcWhitelistSubjects implements WhitelistSubjects {

    private static final String FIND_MATCH = """
            SELECT alert.account_id, version.source, entry.version_id, entry.entry_id, entry.party_type
              FROM aml_alert_sanctions_match matched
              JOIN aml_alert alert USING (alert_id)
              JOIN sanctions_list_version version ON version.version_id = matched.list_version_id
              JOIN sanctions_list_entry entry
                ON entry.version_id = matched.list_version_id AND entry.entry_id = matched.list_entry_id
             WHERE matched.alert_id = :alertId""";
    private static final String FIND_NAMES = """
            SELECT name FROM sanctions_list_name WHERE version_id = :versionId AND entry_id = :entryId
             ORDER BY position""";

    private final JdbcClient jdbc;

    JdbcWhitelistSubjects(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<WhitelistSubject> ofAlert(AlertId alert) {
        return jdbc.sql(FIND_MATCH).param("alertId", alert.value())
                .query((row, number) -> matched(row)).optional()
                .map(matched -> new WhitelistSubject(
                        new MatchGroupingKey(matched.account(), matched.source(), matched.entry()), alert,
                        matched.version(), ListEntryDigest.of(new SanctionsListEntry(matched.entry(),
                                matched.partyType(), names(matched)))));
    }

    private List<ListedName> names(Matched matched) {
        return jdbc.sql(FIND_NAMES)
                .param("versionId", matched.version().value())
                .param("entryId", matched.entry().value())
                .query(String.class).list().stream().map(ListedName::new).toList();
    }

    private static Matched matched(ResultSet row) throws SQLException {
        return new Matched(new AccountId(row.getObject("account_id", UUID.class)),
                SanctionsSource.valueOf(row.getString("source")),
                new SanctionsListVersionId(row.getObject("version_id", UUID.class)),
                new ListEntryId(row.getString("entry_id")), PartyType.valueOf(row.getString("party_type")));
    }

    private record Matched(AccountId account, SanctionsSource source, SanctionsListVersionId version,
                           ListEntryId entry, PartyType partyType) {
    }
}
