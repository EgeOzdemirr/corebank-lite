package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndex;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectIndexVerification;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectIndexVerifier;
import io.github.egeozdemirr.corebank.audit.domain.subject.UnindexedReason;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Compares a generation of the subject index with the whole chain, in both directions (ADR-0039). Records and index are
 * read in one repeatable-read snapshot, so what is appended meanwhile is in both or in neither.
 */
public class SubjectIndexComparisonStep {

    /** Before every record, also before a line of the index that names a number no record can have. */
    private static final long BEFORE_ALL = Long.MIN_VALUE;
    private static final long TO_THE_END = Long.MAX_VALUE;

    private final AuditTrailReader trail;
    private final SubjectReader subjectReader;
    private final SubjectIndex index;
    private final ErasedMessages erasedMessages;
    private final int pageSize;

    /** {@code pageSize} is positive; the configuration checks it at startup. */
    public SubjectIndexComparisonStep(AuditTrailReader trail, SubjectReader subjectReader, SubjectIndex index,
                                      ErasedMessages erasedMessages, int pageSize) {
        this.trail = trail;
        this.subjectReader = subjectReader;
        this.index = index;
        this.erasedMessages = erasedMessages;
        this.pageSize = pageSize;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SubjectIndexVerification compare(IndexGeneration generation) {
        SubjectIndexVerifier verifier = new SubjectIndexVerifier(generation.number());
        ErasedMessages.Explanations explanations = erasedMessages.onRecord();
        long reached = BEFORE_ALL;
        while (reached < TO_THE_END) {
            List<AuditRecord> page = trail.readAfter(reached, pageSize);
            page.forEach(record -> check(record, verifier, explanations));
            long end = page.size() < pageSize ? TO_THE_END : page.getLast().sequenceNumber();
            verifier.endPage(index.entries(generation, reached, end));
            reached = end;
        }
        return verifier.finish();
    }

    private void check(AuditRecord record, SubjectIndexVerifier verifier, ErasedMessages.Explanations explanations) {
        RecordSubjects subjects = subjectReader.subjectsOf(record);
        if (!subjects.incomplete().equals(Optional.of(UnindexedReason.UNREADABLE))) {
            verifier.readable(index.entriesFor(record.sequenceNumber(), subjects));
            return;
        }
        OptionalInt destroyedKey = explanations.destroyedKeyOf(record);
        if (destroyedKey.isPresent()) {
            verifier.erased(record.sequenceNumber(), destroyedKey.getAsInt());
        } else {
            verifier.unreadable(record.sequenceNumber());
        }
    }
}
