package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.port.CollectionPositions;
import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition;
import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition.SeenEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** One row per list in {@code identity_event_position}. */
@Repository
class JdbcCollectionPositions implements CollectionPositions {

    private static final String FIND = """
            SELECT source, last_event_id, last_event_at, complete_at, recording_off
            FROM identity_event_position
            WHERE source = :source
            """;

    private static final String SAVE = """
            INSERT INTO identity_event_position (source, last_event_id, last_event_at, complete_at, recording_off)
            VALUES (:source, :lastEventId, :lastEventAt, :completeAt, :recordingOff)
            ON CONFLICT (source) DO UPDATE
            SET last_event_id = EXCLUDED.last_event_id, last_event_at = EXCLUDED.last_event_at,
                complete_at = EXCLUDED.complete_at, recording_off = EXCLUDED.recording_off
            """;

    private final JdbcClient jdbcClient;

    JdbcCollectionPositions(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Optional<CollectionPosition> find(IdentityEventSource source) {
        return jdbcClient.sql(FIND).param("source", source.name())
                .query((row, number) -> toPosition(row)).optional();
    }

    @Override
    public void save(CollectionPosition position) {
        SeenEvent lastSeen = position.lastSeen();
        jdbcClient.sql(SAVE)
                .param("source", position.source().name())
                .param("lastEventId", lastSeen == null ? null : lastSeen.id())
                .param("lastEventAt", lastSeen == null ? null : utc(lastSeen.occurredAt()))
                .param("completeAt", position.completeAt() == null ? null : utc(position.completeAt()))
                .param("recordingOff", position.recordingOff())
                .update();
    }

    private static CollectionPosition toPosition(ResultSet row) throws SQLException {
        UUID lastEventId = row.getObject("last_event_id", UUID.class);
        SeenEvent lastSeen = lastEventId == null ? null : new SeenEvent(lastEventId, instant(row, "last_event_at"));
        return new CollectionPosition(IdentityEventSource.valueOf(row.getString("source")), lastSeen,
                instant(row, "complete_at"), row.getBoolean("recording_off"));
    }

    private static Instant instant(ResultSet row, String column) throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }

    private static OffsetDateTime utc(Instant time) {
        return OffsetDateTime.ofInstant(time, ZoneOffset.UTC);
    }
}
