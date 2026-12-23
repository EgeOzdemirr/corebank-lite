package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.AlertedEntries;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyType;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The list versions stored R05 alerts matched an entry in (V6), with what each said about the entry. */
@Repository
class JdbcAlertedEntries implements AlertedEntries {

    private static final String FIND_VERSIONS = """
            SELECT DISTINCT entry.version_id, entry.party_type
              FROM aml_alert_sanctions_match matched
              JOIN sanctions_list_entry entry
                ON entry.version_id = matched.list_version_id AND entry.entry_id = matched.list_entry_id
             WHERE matched.grouping_key = :groupingKey""";

    private final JdbcClient jdbc;
    private final ListedEntryDigests digests;

    JdbcAlertedEntries(JdbcClient jdbc, ListedEntryDigests digests) {
        this.jdbc = jdbc;
        this.digests = digests;
    }

    @Override
    public List<ListEntryDigest> digestsOf(MatchGroupingKey match) {
        return jdbc.sql(FIND_VERSIONS).param("groupingKey", match.toString())
                .query((row, number) -> new Alerted(new SanctionsListVersionId(row.getObject("version_id", UUID.class)),
                        PartyType.valueOf(row.getString("party_type"))))
                .list().stream()
                .map(alerted -> digests.of(alerted.version(), match.entry(), alerted.partyType()))
                .toList();
    }

    private record Alerted(SanctionsListVersionId version, PartyType partyType) {
    }
}
