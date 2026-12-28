package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditChainHead;
import io.github.egeozdemirr.corebank.audit.application.port.IndexGenerations;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndexMessages;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Starts and activates the generations of the subject index (ADR-0039). Every activation is a record of the chain, with
 * its reason: an index that was replaced without a word could have hidden a record until then.
 */
@Component
public class SubjectIndexGenerations {

    /** Who records what no user asked for (ADR-0008); also the job's name. */
    public static final String JOB = "audit-subject-index";
    static final String EVENT_TYPE = "AuditSubjectIndexBuilt";
    private static final String SYSTEM_ACTOR = "system:" + JOB;
    private static final int SCHEMA_VERSION = 1;

    private final AuditChainHead chainHead;
    private final IndexGenerations generations;
    private final IndexRequirements requirements;
    private final AuditChainRecorder chain;
    private final SubjectIndexMessages messages;
    private final Clock clock;

    public SubjectIndexGenerations(AuditChainHead chainHead, IndexGenerations generations,
                                   IndexRequirements requirements, AuditChainRecorder chain,
                                   SubjectIndexMessages messages, Clock clock) {
        this.chainHead = chainHead;
        this.generations = generations;
        this.requirements = requirements;
        this.chain = chain;
        this.messages = messages;
        this.clock = clock;
    }

    /**
     * The newest generation if it is as required, or else a new one. The head stays locked while a generation starts,
     * so every record is either among those to fill in or appended after it and indexed then; none falls between.
     */
    @Transactional
    public IndexGeneration currentOrStarted() {
        Optional<IndexGeneration> newest = generations.newest();
        Optional<GenerationReason> reason = newest.map(requirements::reasonToReplace)
                .orElse(Optional.of(GenerationReason.INITIAL));
        return reason.map(this::start).or(() -> newest).orElseThrow();
    }

    private IndexGeneration start(GenerationReason reason) {
        long lastRecord = chainHead.lockForAppend().sequenceNumber();
        return generations.start(reason, requirements, lastRecord, clock.instant());
    }

    /** Lets a filled generation answer searches and records that in the chain, in one transaction. */
    @Transactional
    public SubjectIndexBuild activate(IndexGeneration generation) {
        SubjectIndexBuild build = new SubjectIndexBuild(generation, generations.unindexedRecords(generation),
                differenceTo(generation));
        Instant now = clock.instant();
        generations.activate(generation, now);
        UUID id = UUID.randomUUID();
        EventEnvelope envelope = new EventEnvelope(id, EVENT_TYPE, SCHEMA_VERSION, ReadAuditRecordsService.SOURCE, now,
                id.toString(), SYSTEM_ACTOR);
        chain.append(new AuditedEvent(envelope, messages.messageOf(envelope, build)));
        return build;
    }

    private Optional<IndexDifference> differenceTo(IndexGeneration generation) {
        return generations.active()
                .filter(before -> before.currentKey() && before.rulesVersion() == generation.rulesVersion())
                .map(before -> generations.difference(generation, before));
    }

    /** What a retired generation indexed is of no use to anybody; that it existed stays on record. */
    @Transactional
    public int removeRetired() {
        return generations.removeRetired();
    }
}
