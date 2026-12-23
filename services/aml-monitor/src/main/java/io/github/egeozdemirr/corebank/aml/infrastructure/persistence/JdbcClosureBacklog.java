package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.ClosureBacklog;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcClosureBacklog implements ClosureBacklog {

    private static final String OLDEST = """
            SELECT proposed_at FROM aml_case WHERE status = 'PENDING_CLOSURE'
             ORDER BY proposed_at LIMIT 1""";

    private final JdbcClient jdbc;

    JdbcClosureBacklog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Instant> oldestProposal() {
        return jdbc.sql(OLDEST).query((row, number) -> Rows.instant(row, "proposed_at")).optional();
    }
}
