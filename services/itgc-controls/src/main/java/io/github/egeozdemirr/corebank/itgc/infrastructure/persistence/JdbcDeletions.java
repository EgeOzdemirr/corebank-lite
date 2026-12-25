package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.Deletions;
import io.github.egeozdemirr.corebank.itgc.domain.retention.Deletion;
import io.github.egeozdemirr.corebank.itgc.domain.retention.RetainedItem;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The tested_deletion table; the database refuses to change or remove a row (V11). */
@Repository
class JdbcDeletions implements Deletions {

    private final JdbcClient jdbc;

    JdbcDeletions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(Deletion deletion) {
        jdbc.sql("""
                        INSERT INTO tested_deletion (event_id, item, subject_id, claimed_decided_at, deleted_at)
                        VALUES (:eventId, :item, :subjectId, :claimedDecidedAt, :deletedAt)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", deletion.eventId())
                .param("item", deletion.item().name())
                .param("subjectId", deletion.subjectId())
                .param("claimedDecidedAt", Timestamp.from(deletion.claimedDecidedAt()))
                .param("deletedAt", Timestamp.from(deletion.deletedAt()))
                .update();
    }

    @Override
    public List<Deletion> all() {
        return jdbc.sql("SELECT event_id, item, subject_id, claimed_decided_at, deleted_at FROM tested_deletion")
                .query((row, rowNumber) -> deletion(row)).list();
    }

    private static Deletion deletion(ResultSet row) throws SQLException {
        return new Deletion(row.getObject("event_id", UUID.class), RetainedItem.valueOf(row.getString("item")),
                row.getObject("subject_id", UUID.class), row.getTimestamp("claimed_decided_at").toInstant(),
                row.getTimestamp("deleted_at").toInstant());
    }
}
