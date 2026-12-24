package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.SodMatrixVersion;
import io.github.egeozdemirr.corebank.itgc.application.SodMatrixVersions;
import java.sql.Timestamp;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The sod_matrix_version table; the database refuses to change or remove a row (V1__sod_matrix.sql). */
@Repository
class JdbcSodMatrixVersions implements SodMatrixVersions {

    private final JdbcClient jdbc;

    JdbcSodMatrixVersions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addIfAbsent(SodMatrixVersion version) {
        // Instances starting together may add the same version; the first one wins and the others compare with it.
        jdbc.sql("""
                        INSERT INTO sod_matrix_version (version, content, registered_at)
                        VALUES (:version, :content, :registeredAt)
                        ON CONFLICT (version) DO NOTHING""")
                .param("version", version.version())
                .param("content", version.content())
                .param("registeredAt", Timestamp.from(version.registeredAt()))
                .update();
    }

    @Override
    public Optional<SodMatrixVersion> find(int version) {
        return jdbc.sql("SELECT version, content, registered_at FROM sod_matrix_version WHERE version = :version")
                .param("version", version)
                .query((row, rowNumber) -> new SodMatrixVersion(row.getInt("version"), row.getString("content"),
                        row.getTimestamp("registered_at").toInstant()))
                .optional();
    }
}
