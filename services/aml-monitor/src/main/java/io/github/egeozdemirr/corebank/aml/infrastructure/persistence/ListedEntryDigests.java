package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyType;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * What a recorded list version said about an entry (V4), which the database keeps for good. The digest is calculated by
 * the domain from the stored names, as for the lists in force, so the two can be compared.
 */
@Component
class ListedEntryDigests {

    private static final String FIND_NAMES = """
            SELECT name FROM sanctions_list_name WHERE version_id = :versionId AND entry_id = :entryId
             ORDER BY position""";

    private final JdbcClient jdbc;

    ListedEntryDigests(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    ListEntryDigest of(SanctionsListVersionId version, ListEntryId entry, PartyType partyType) {
        List<ListedName> names = jdbc.sql(FIND_NAMES)
                .param("versionId", version.value())
                .param("entryId", entry.value())
                .query(String.class).list().stream().map(ListedName::new).toList();
        return ListEntryDigest.of(new SanctionsListEntry(entry, partyType, names));
    }
}
