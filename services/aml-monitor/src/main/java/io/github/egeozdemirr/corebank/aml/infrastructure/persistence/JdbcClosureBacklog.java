package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.ClosureBacklog;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcClosureBacklog implements ClosureBacklog {

    private static final String WAITING = """
            SELECT proposed_at FROM aml_case WHERE status = 'PENDING_CLOSURE'
             ORDER BY proposed_at""";

    private final JdbcClient jdbc;

    JdbcClosureBacklog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Instant> proposals() {
        return jdbc.sql(WAITING).query((row, number) -> Rows.instant(row, "proposed_at")).list();
    }
}
