package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What one audit record is about.
 *
 * @param subjects   the subjects that could be read; a record may have none
 * @param incomplete why there may be others, or empty if these are all
 */
public record RecordSubjects(Set<Subject> subjects, Optional<UnindexedReason> incomplete) {

    public RecordSubjects {
        subjects = Set.copyOf(subjects);
        Objects.requireNonNull(incomplete, "incomplete");
    }

    public static RecordSubjects all(Set<Subject> subjects) {
        return new RecordSubjects(subjects, Optional.empty());
    }

    public static RecordSubjects unknown(UnindexedReason reason) {
        return new RecordSubjects(Set.of(), Optional.of(reason));
    }
}
