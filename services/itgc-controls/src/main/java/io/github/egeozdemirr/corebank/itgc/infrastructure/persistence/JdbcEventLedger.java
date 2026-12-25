package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.EventLedger;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The event_position and untested_events tables; rows of the second are never changed or removed (V10). */
@Repository
class JdbcEventLedger implements EventLedger {

    private static final String TOPIC = "topic";
    private static final String PARTITION = "partition";

    private final JdbcClient jdbc;

    JdbcEventLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long nextOffset(EventPosition position) {
        return jdbc.sql("SELECT next_offset FROM event_position WHERE topic = :topic AND partition = :partition")
                .param(TOPIC, position.topic())
                .param(PARTITION, position.partition())
                .query(Long.class).optional().orElse(0L);
    }

    @Override
    public void moveBehind(EventPosition position) {
        jdbc.sql("""
                        INSERT INTO event_position (topic, partition, next_offset)
                        VALUES (:topic, :partition, :nextOffset)
                        ON CONFLICT (topic, partition) DO UPDATE SET next_offset = excluded.next_offset""")
                .param(TOPIC, position.topic())
                .param(PARTITION, position.partition())
                .param("nextOffset", position.offset() + 1)
                .update();
    }

    @Override
    public void addUntested(UntestedEvents events) {
        EventPosition last = events.last();
        jdbc.sql("""
                        INSERT INTO untested_events
                            (source, topic, partition, first_offset, last_offset, recorded_at, cause)
                        VALUES (:source, :topic, :partition, :firstOffset, :lastOffset, :recordedAt, :cause)
                        ON CONFLICT (topic, partition, first_offset, recorded_at) DO NOTHING""")
                .param("source", last.source().name())
                .param(TOPIC, last.topic())
                .param(PARTITION, last.partition())
                .param("firstOffset", events.firstOffset())
                .param("lastOffset", last.offset())
                .param("recordedAt", Timestamp.from(last.recordedAt()))
                .param("cause", events.cause().name())
                .update();
    }

    @Override
    public List<UntestedEvents> untested(EventSource source) {
        return jdbc.sql("""
                        SELECT source, topic, partition, first_offset, last_offset, recorded_at, cause
                          FROM untested_events WHERE source = :source""")
                .param("source", source.name())
                .query((row, rowNumber) -> untested(row)).list();
    }

    private static UntestedEvents untested(ResultSet row) throws SQLException {
        return new UntestedEvents(new EventPosition(EventSource.valueOf(row.getString("source")),
                row.getString(TOPIC), row.getInt(PARTITION), row.getLong("last_offset"),
                row.getTimestamp("recorded_at").toInstant()), row.getLong("first_offset"),
                UntestedEvents.Cause.valueOf(row.getString("cause")));
    }
}
