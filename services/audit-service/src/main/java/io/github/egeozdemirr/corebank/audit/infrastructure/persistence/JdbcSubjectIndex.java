package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndex;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexEntry;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.SubjectTags;
import java.util.HexFormat;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Insert-only access to the subject index; its triggers refuse everything else while a generation is in use. */
@Repository
class JdbcSubjectIndex implements SubjectIndex {

    /** A generation with another key could not be searched for these rows, and a new one is about to replace it. */
    private static final String EVERY_GENERATION_IN_USE = """
            FROM audit_subject_generation
            WHERE retired_at IS NULL AND key_check = :keyCheck
            """;

    private static final String THIS_GENERATION = """
            FROM audit_subject_generation
            WHERE generation = :generation
            """;

    private static final String ADD_SUBJECTS = """
            INSERT INTO audit_record_subject (generation, subject_tag, sequence_number)
            SELECT generation, unnest(:tags), :sequenceNumber
            """;

    private static final String ADD_UNINDEXED = """
            INSERT INTO audit_record_unindexed (generation, sequence_number, reason)
            SELECT generation, :sequenceNumber, :reason
            """;

    private static final Statements INTO_EVERY_GENERATION_IN_USE =
            new Statements(ADD_SUBJECTS + EVERY_GENERATION_IN_USE, ADD_UNINDEXED + EVERY_GENERATION_IN_USE);
    private static final Statements INTO_THIS_GENERATION =
            new Statements(ADD_SUBJECTS + THIS_GENERATION, ADD_UNINDEXED + THIS_GENERATION);

    private static final String ENTRIES = """
            SELECT sequence_number, encode(subject_tag, 'hex') AS content
            FROM audit_record_subject
            WHERE generation = :generation AND sequence_number > :after AND sequence_number <= :upTo
            UNION ALL
            SELECT sequence_number, reason
            FROM audit_record_unindexed
            WHERE generation = :generation AND sequence_number > :after AND sequence_number <= :upTo
            """;

    private final JdbcClient jdbcClient;
    private final SubjectTags tags;

    JdbcSubjectIndex(JdbcClient jdbcClient, SubjectTags tags) {
        this.jdbcClient = jdbcClient;
        this.tags = tags;
    }

    @Override
    public void add(long sequenceNumber, RecordSubjects subjects) {
        insert(INTO_EVERY_GENERATION_IN_USE, "keyCheck", tags.keyCheck(), sequenceNumber, subjects);
    }

    @Override
    public void fill(IndexGeneration generation, long sequenceNumber, RecordSubjects subjects) {
        insert(INTO_THIS_GENERATION, "generation", generation.number(), sequenceNumber, subjects);
    }

    @Override
    public Set<IndexEntry> entriesFor(long sequenceNumber, RecordSubjects subjects) {
        return Stream.concat(
                        subjects.subjects().stream().map(subject -> HexFormat.of().formatHex(tags.of(subject))),
                        subjects.incomplete().stream().map(Enum::name))
                .map(content -> new IndexEntry(sequenceNumber, content))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Set<IndexEntry> entries(IndexGeneration generation, long after, long upTo) {
        return Set.copyOf(jdbcClient.sql(ENTRIES)
                .param("generation", generation.number())
                .param("after", after)
                .param("upTo", upTo)
                .query((row, number) -> new IndexEntry(row.getLong("sequence_number"), row.getString("content")))
                .list());
    }

    private void insert(Statements statements, String name, Object value, long sequenceNumber,
                        RecordSubjects subjects) {
        if (!subjects.subjects().isEmpty()) {
            jdbcClient.sql(statements.addSubjects()).param(name, value).param("sequenceNumber", sequenceNumber)
                    .param("tags", subjects.subjects().stream().map(tags::of).toArray(byte[][]::new))
                    .update();
        }
        subjects.incomplete().ifPresent(reason -> jdbcClient.sql(statements.addUnindexed()).param(name, value)
                .param("sequenceNumber", sequenceNumber).param("reason", reason.name()).update());
    }

    /** Whole statements, put together from constants only. */
    private record Statements(String addSubjects, String addUnindexed) {
    }
}
