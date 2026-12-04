package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The single row of {@code audit_chain_head}; its trigger lets it move forward only one record at a time. */
@Repository
class JdbcAuditChainHead implements AuditChainHead {

    static final String READ = "SELECT last_sequence_number, last_hash FROM audit_chain_head";

    private static final String LOCK = READ + " FOR UPDATE";

    private static final String ADVANCE = """
            UPDATE audit_chain_head
            SET last_sequence_number = :sequenceNumber, last_hash = :hash, updated_at = :updatedAt
            """;

    private final JdbcClient jdbcClient;
    private final Clock clock;

    JdbcAuditChainHead(JdbcClient jdbcClient, Clock clock) {
        this.jdbcClient = jdbcClient;
        this.clock = clock;
    }

    @Override
    public ChainHead lockForAppend() {
        return jdbcClient.sql(LOCK).query(JdbcAuditChainHead::toHead).single();
    }

    @Override
    public void advanceTo(ChainHead head) {
        jdbcClient.sql(ADVANCE)
                .param("sequenceNumber", head.sequenceNumber())
                .param("hash", head.hash().hex())
                .param("updatedAt", OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC))
                .update();
    }

    static ChainHead toHead(ResultSet row, int rowNumber) throws SQLException {
        return new ChainHead(row.getLong("last_sequence_number"), new ChainHash(row.getString("last_hash")));
    }
}
