package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Knows what an event is about because the test said so; every other event is about nothing. */
public final class FakeSubjectReader implements SubjectReader {

    private final Map<UUID, RecordSubjects> subjects = new HashMap<>();

    public void put(UUID eventId, RecordSubjects about) {
        subjects.put(eventId, about);
    }

    @Override
    public RecordSubjects subjectsOf(AuditedEvent event) {
        return of(event.envelope().eventId());
    }

    @Override
    public RecordSubjects subjectsOf(AuditRecord record) {
        return of(record.envelope().eventId());
    }

    private RecordSubjects of(UUID eventId) {
        return subjects.getOrDefault(eventId, RecordSubjects.all(Set.of()));
    }
}
