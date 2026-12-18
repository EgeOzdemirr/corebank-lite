package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.SanctionsListStore;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The loaded sanctions lists in PostgreSQL; every table refuses updates and deletes (V4). */
@Repository
class JdbcSanctionsListStore implements SanctionsListStore {

    private static final String VERSION_ID = "versionId";
    private static final String ENTRY_ID = "entryId";
    private static final String INSERT_VERSION = """
            INSERT INTO sanctions_list_version (version_id, source, published_at, file_sha256, entry_count, loaded_by,
                                                loaded_at)
            VALUES (:versionId, :source, :publishedAt, :digest, :entryCount, :loadedBy, :loadedAt)
            ON CONFLICT (version_id) DO NOTHING""";
    private static final String INSERT_ENTRY = """
            INSERT INTO sanctions_list_entry (version_id, entry_id, party_type)
            VALUES (:versionId, :entryId, :partyType)""";
    private static final String INSERT_NAME = """
            INSERT INTO sanctions_list_name (version_id, entry_id, position, name)
            VALUES (:versionId, :entryId, :position, :name)""";
    private static final String FIND_VERSION = """
            SELECT version_id, source, published_at, file_sha256, entry_count, loaded_by, loaded_at
              FROM sanctions_list_version WHERE version_id = :versionId""";

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate batches;

    JdbcSanctionsListStore(JdbcClient jdbc, NamedParameterJdbcTemplate batches) {
        this.jdbc = jdbc;
        this.batches = batches;
    }

    @Override
    public boolean addIfAbsent(SanctionsListVersion version, List<SanctionsListEntry> entries) {
        boolean added = jdbc.sql(INSERT_VERSION)
                .param(VERSION_ID, version.versionId().value())
                .param("source", version.source().name())
                .param("publishedAt", Timestamp.from(version.publishedAt()))
                .param("digest", version.digest().hex())
                .param("entryCount", version.entryCount())
                .param("loadedBy", version.loadedBy())
                .param("loadedAt", Timestamp.from(version.loadedAt()))
                .update() == 1;
        if (added) {
            addEntries(version.versionId(), entries);
        }
        return added;
    }

    @Override
    public Optional<SanctionsListVersion> find(SanctionsListVersionId versionId) {
        return jdbc.sql(FIND_VERSION).param(VERSION_ID, versionId.value())
                .query((row, rowNumber) -> version(row)).optional();
    }

    private void addEntries(SanctionsListVersionId versionId, List<SanctionsListEntry> entries) {
        List<SqlParameterSource> entryRows = new ArrayList<>();
        List<SqlParameterSource> nameRows = new ArrayList<>();
        for (SanctionsListEntry entry : entries) {
            entryRows.add(new MapSqlParameterSource()
                    .addValue(VERSION_ID, versionId.value())
                    .addValue(ENTRY_ID, entry.entryId().value())
                    .addValue("partyType", entry.partyType().name()));
            List<ListedName> names = entry.names();
            for (int position = 0; position < names.size(); position++) {
                nameRows.add(new MapSqlParameterSource()
                        .addValue(VERSION_ID, versionId.value())
                        .addValue(ENTRY_ID, entry.entryId().value())
                        .addValue("position", position)
                        .addValue("name", names.get(position).value()));
            }
        }
        batches.batchUpdate(INSERT_ENTRY, entryRows.toArray(SqlParameterSource[]::new));
        batches.batchUpdate(INSERT_NAME, nameRows.toArray(SqlParameterSource[]::new));
    }

    private static SanctionsListVersion version(ResultSet row) throws SQLException {
        return new SanctionsListVersion(
                new SanctionsListVersionId(row.getObject("version_id", UUID.class)),
                SanctionsSource.valueOf(row.getString("source")),
                row.getTimestamp("published_at").toInstant(),
                new ListDigest(row.getString("file_sha256")),
                row.getInt("entry_count"),
                row.getString("loaded_by"),
                row.getTimestamp("loaded_at").toInstant());
    }
}
