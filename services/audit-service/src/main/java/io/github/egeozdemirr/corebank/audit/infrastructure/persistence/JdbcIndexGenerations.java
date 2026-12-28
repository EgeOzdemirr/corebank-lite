package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.port.IndexGenerations;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.SubjectTags;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** One row per build in {@code audit_subject_generation}; its trigger lets a generation only move forward. */
@Repository
class JdbcIndexGenerations implements IndexGenerations {

    private static final String COLUMNS = """
             generation, reason, rules_version, key_check = :keyCheck AS current_key, rebuild_request, backfill_up_to,
             filled_up_to, activated_at IS NOT NULL AS active
            """;

    private static final String NEWEST = "SELECT" + COLUMNS + """
            FROM audit_subject_generation
            WHERE retired_at IS NULL
            ORDER BY generation DESC
            LIMIT 1
            """;

    private static final String ACTIVE = "SELECT" + COLUMNS + """
            FROM audit_subject_generation
            WHERE activated_at IS NOT NULL AND retired_at IS NULL
            """;

    /** Whoever retires it waits; a record that is appended meanwhile does not, its foreign key asks for less. */
    private static final String HOLD_ACTIVE = ACTIVE + "FOR SHARE";

    private static final String RETIRE_UNUSABLE = """
            UPDATE audit_subject_generation SET retired_at = :at
            WHERE retired_at IS NULL AND (activated_at IS NULL OR key_check <> :keyCheck)
            """;

    private static final String START = """
            INSERT INTO audit_subject_generation (generation, reason, rules_version, key_check, rebuild_request,
                                                  backfill_up_to, filled_up_to, started_at)
            SELECT COALESCE(MAX(generation), 0) + 1, :reason, :rulesVersion, :keyCheck, :rebuildRequest,
                   :backfillUpTo, 0, :at
            FROM audit_subject_generation
            RETURNING""" + COLUMNS;

    private static final String FILLED_UP_TO = """
            UPDATE audit_subject_generation SET filled_up_to = :filledUpTo WHERE generation = :generation
            RETURNING""" + COLUMNS;

    private static final String RETIRE_ACTIVE = """
            UPDATE audit_subject_generation SET retired_at = :at WHERE activated_at IS NOT NULL AND retired_at IS NULL
            """;

    private static final String ACTIVATE = """
            UPDATE audit_subject_generation SET activated_at = :at WHERE generation = :generation
            """;

    /**
     * The pairs of a subject and a record that one generation has and the other has not, without the records the other
     * could not read: that a message was erased since does not make what was indexed before unfounded.
     */
    private static final String ONLY_IN_ONE = """
            SELECT COUNT(*) FROM (
                SELECT subject_tag, sequence_number FROM audit_record_subject WHERE generation = :generation
                EXCEPT
                SELECT subject_tag, sequence_number FROM audit_record_subject WHERE generation = :other) AS only_in_one
            WHERE NOT EXISTS (SELECT 1 FROM audit_record_unindexed AS unread
                              WHERE unread.generation = :other AND unread.reason = 'UNREADABLE'
                                AND unread.sequence_number = only_in_one.sequence_number)
            """;

    private static final String UNINDEXED = """
            SELECT COUNT(*) FROM audit_record_unindexed WHERE generation = :generation AND sequence_number <= :upTo
            """;

    private static final String REMOVE_RETIRED_SUBJECTS = """
            DELETE FROM audit_record_subject
            WHERE generation IN (SELECT generation FROM audit_subject_generation WHERE retired_at IS NOT NULL)
            """;

    private static final String REMOVE_RETIRED_UNINDEXED = """
            DELETE FROM audit_record_unindexed
            WHERE generation IN (SELECT generation FROM audit_subject_generation WHERE retired_at IS NOT NULL)
            """;

    private static final String KEY_CHECK = "keyCheck";
    private static final String GENERATION = "generation";

    private final JdbcClient jdbcClient;
    private final SubjectTags tags;

    JdbcIndexGenerations(JdbcClient jdbcClient, SubjectTags tags) {
        this.jdbcClient = jdbcClient;
        this.tags = tags;
    }

    @Override
    public Optional<IndexGeneration> newest() {
        return find(NEWEST);
    }

    @Override
    public Optional<IndexGeneration> active() {
        return find(ACTIVE);
    }

    @Override
    public Optional<IndexGeneration> holdActive() {
        return find(HOLD_ACTIVE);
    }

    @Override
    public IndexGeneration start(GenerationReason reason, IndexRequirements requirements, long backfillUpTo,
                                 Instant at) {
        jdbcClient.sql(RETIRE_UNUSABLE).param("at", utc(at)).param(KEY_CHECK, tags.keyCheck()).update();
        return jdbcClient.sql(START)
                .param("reason", reason.name())
                .param("rulesVersion", requirements.rulesVersion())
                .param(KEY_CHECK, tags.keyCheck())
                .param("rebuildRequest", requirements.rebuildRequest())
                .param("backfillUpTo", backfillUpTo)
                .param("at", utc(at))
                .query((row, number) -> toGeneration(row)).single();
    }

    @Override
    public IndexGeneration filledUpTo(IndexGeneration generation, long sequenceNumber) {
        return jdbcClient.sql(FILLED_UP_TO)
                .param("filledUpTo", sequenceNumber)
                .param(GENERATION, generation.number())
                .param(KEY_CHECK, tags.keyCheck())
                .query((row, number) -> toGeneration(row)).single();
    }

    @Override
    public void activate(IndexGeneration generation, Instant at) {
        jdbcClient.sql(RETIRE_ACTIVE).param("at", utc(at)).update();
        jdbcClient.sql(ACTIVATE).param("at", utc(at)).param(GENERATION, generation.number()).update();
    }

    @Override
    public IndexDifference difference(IndexGeneration generation, IndexGeneration before) {
        return new IndexDifference(onlyInOne(generation, before), onlyInOne(before, generation));
    }

    @Override
    public long unindexedRecords(IndexGeneration generation, long upTo) {
        return jdbcClient.sql(UNINDEXED).param(GENERATION, generation.number()).param("upTo", upTo)
                .query(Long.class).single();
    }

    @Override
    public int removeRetired() {
        return jdbcClient.sql(REMOVE_RETIRED_SUBJECTS).update() + jdbcClient.sql(REMOVE_RETIRED_UNINDEXED).update();
    }

    private Optional<IndexGeneration> find(String query) {
        return jdbcClient.sql(query).param(KEY_CHECK, tags.keyCheck())
                .query((row, number) -> toGeneration(row)).optional();
    }

    private long onlyInOne(IndexGeneration generation, IndexGeneration other) {
        return jdbcClient.sql(ONLY_IN_ONE).param(GENERATION, generation.number()).param("other", other.number())
                .query(Long.class).single();
    }

    private static IndexGeneration toGeneration(ResultSet row) throws SQLException {
        return new IndexGeneration(row.getInt("generation"), GenerationReason.valueOf(row.getString("reason")),
                row.getInt("rules_version"), row.getBoolean("current_key"), row.getInt("rebuild_request"),
                row.getLong("backfill_up_to"), row.getLong("filled_up_to"), row.getBoolean("active"));
    }

    private static OffsetDateTime utc(Instant time) {
        return OffsetDateTime.ofInstant(time, ZoneOffset.UTC);
    }
}
