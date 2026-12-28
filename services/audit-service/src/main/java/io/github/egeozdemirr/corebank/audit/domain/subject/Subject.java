package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.Objects;
import java.util.UUID;

/** One thing an audit record is about. */
public record Subject(SubjectType type, UUID id) {

    public Subject {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(id, "id");
    }
}
