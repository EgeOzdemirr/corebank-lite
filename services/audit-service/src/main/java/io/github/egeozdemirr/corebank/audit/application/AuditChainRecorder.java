package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.application.port.PayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndex;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EncryptedPayload;
import java.time.Clock;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Appends one event to the audit chain (ADR-0011): encrypts its message (ADR-0014), locks the chain head, appends the
 * record linked to the head, indexes it by what it is about (ADR-0039) and moves the head. The message is encrypted and
 * read before the head is locked, so other appends wait no longer than they must. The head stays locked until the
 * caller's transaction ends, so appending is the last thing a transaction does.
 */
@Component
public class AuditChainRecorder {

    private final AuditChainHead chainHead;
    private final AuditTrailWriter trailWriter;
    private final PayloadEncryptor payloadEncryptor;
    private final SubjectReader subjectReader;
    private final SubjectIndex subjectIndex;
    private final Clock clock;

    public AuditChainRecorder(AuditChainHead chainHead, AuditTrailWriter trailWriter,
                              PayloadEncryptor payloadEncryptor, SubjectReader subjectReader,
                              SubjectIndex subjectIndex, Clock clock) {
        this.chainHead = chainHead;
        this.trailWriter = trailWriter;
        this.payloadEncryptor = payloadEncryptor;
        this.subjectReader = subjectReader;
        this.subjectIndex = subjectIndex;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuditRecord append(AuditedEvent event) {
        EncryptedPayload payload = payloadEncryptor.encrypt(event.envelope().eventId(), event.payload());
        RecordSubjects subjects = subjectReader.subjectsOf(event);
        ChainHead head = chainHead.lockForAppend();
        AuditRecord record = AuditRecord.append(head, event.envelope(), payload, clock.instant());
        trailWriter.append(record);
        subjectIndex.add(record.sequenceNumber(), subjects);
        chainHead.advanceTo(record.asHead());
        return record;
    }
}
