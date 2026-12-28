package io.github.egeozdemirr.corebank.audit.infrastructure.persistence;

import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndex;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.infrastructure.crypto.SubjectTags;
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
