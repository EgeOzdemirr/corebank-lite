package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.port.TransferPolicyVersions;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The transfer_policy_version table; the database refuses to change or remove a row (V14). */
@Repository
class JdbcTransferPolicyVersions implements TransferPolicyVersions {

    private final JdbcClient jdbc;

    JdbcTransferPolicyVersions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addIfAbsent(int version, String content, Instant registeredAt) {
        jdbc.sql("""
                        INSERT INTO transfer_policy_version (version, content, registered_at)
                        VALUES (:version, :content, :registeredAt)
                        ON CONFLICT (version) DO NOTHING""")
                .param("version", version)
                .param("content", content)
                .param("registeredAt", Timestamp.from(registeredAt))
                .update();
    }

    @Override
    public String contentOf(int version) {
        return jdbc.sql("SELECT content FROM transfer_policy_version WHERE version = :version")
                .param("version", version).query(String.class).single();
    }
}
