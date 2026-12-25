package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.EvidencePacks;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The table itgc_evidence_pack (V13), whose rows the database refuses to change or remove. */
@Repository
class JdbcEvidencePacks implements EvidencePacks {

    private final JdbcClient jdbc;

    JdbcEvidencePacks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(EvidencePack pack) {
        PackSummary summary = pack.summary();
        jdbc.sql("""
                        INSERT INTO itgc_evidence_pack (id, period_version, covers_from, created_by, created_at,
                                                        manifest_sha256, content)
                        VALUES (:id, :periodVersion, :coversFrom, :createdBy, :createdAt, :manifestSha256,
                                :content)""")
                .param("id", summary.id())
                .param("periodVersion", summary.periodVersion())
                .param("coversFrom", Timestamp.from(summary.coversFrom()))
                .param("createdBy", summary.createdBy())
                .param("createdAt", Timestamp.from(summary.createdAt()))
                .param("manifestSha256", summary.manifestSha256())
                .param("content", pack.content(), Types.BINARY)
                .update();
    }

    @Override
    public Optional<EvidencePack> find(UUID id) {
        return jdbc.sql("SELECT * FROM itgc_evidence_pack WHERE id = :id").param("id", id)
                .query((row, number) -> new EvidencePack(summary(row), row.getBytes("content"))).optional();
    }

    @Override
    public List<PackSummary> latest(int limit) {
        return jdbc.sql("""
                        SELECT id, period_version, covers_from, created_by, created_at, manifest_sha256
                        FROM itgc_evidence_pack ORDER BY created_at DESC, id LIMIT :limit""")
                .param("limit", limit).query((row, number) -> summary(row)).list();
    }

    private static PackSummary summary(ResultSet row) throws SQLException {
        return new PackSummary(row.getObject("id", UUID.class), row.getInt("period_version"),
                row.getTimestamp("covers_from").toInstant(), row.getString("created_by"),
                row.getTimestamp("created_at").toInstant(), row.getString("manifest_sha256"));
    }
}
