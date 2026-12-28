package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.subject.Deviation;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectIndexVerification;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.subject.UnindexedReason;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadKeys;
import io.github.egeozdemirr.corebank.audit.support.FakeSubjectReader;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.InMemorySubjectIndex;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class VerifySubjectIndexServiceTest {

    private static final int PAGE_SIZE = 3;
    private static final int RULES = 1;
    private static final int KEY = 1;
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");
    private static final Subject A_CASE = new Subject(SubjectType.CASE, UUID.randomUUID());

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final InMemorySubjectIndex index = new InMemorySubjectIndex();
    private final FakeSubjectReader reader = new FakeSubjectReader();
    private final FakePayloadKeys keys = new FakePayloadKeys();
    private final AuditChainRecorder chain = new AuditChainRecorder(trail, trail, new FakePayloadEncryptor(), reader,
            index, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void withoutAnActiveIndex_thereIsNothingToCheck() {
        assertThat(service(RULES).verify()).isEmpty();
    }

    /** The other rules or the other key would make every line look wrong; the next build is on its way. */
    @Test
    void anIndexWithOtherRulesOrAnotherKey_isNotJudged() {
        activate();
        assertThat(service(RULES + 1).verify()).isEmpty();

        index.changeKey("another key");
        assertThat(service(RULES).verify()).isEmpty();
    }

    @Test
    void anIndexOfSeveralPages_matches() {
        activate();
        IntStream.range(0, 2 * PAGE_SIZE + 1).forEach(record -> append());

        SubjectIndexVerification verification = verify();

        assertThat(verification.indexMatches()).isTrue();
        assertThat(verification.checkedRecords()).isEqualTo(2 * PAGE_SIZE + 1);
    }

    /** A page that is full and the last one: the walk must neither stop early nor go on for ever. */
    @Test
    void aChainThatEndsWithAFullPage_isCheckedToItsEnd() {
        activate();
        List<AuditRecord> records = IntStream.range(0, PAGE_SIZE).mapToObj(record -> append()).toList();
        index.claim(A_CASE, records.getLast().sequenceNumber() + 1);

        assertThat(verify().unfounded()).isEqualTo(deviationAt(PAGE_SIZE + 1));
    }

    @Test
    void aHiddenRecord_andOneThatNeverWasAboutTheCase_areFound() {
        activate();
        AuditRecord hidden = append();
        AuditRecord another = append();
        index.hide(A_CASE, hidden.sequenceNumber());
        index.claim(new Subject(SubjectType.CUSTOMER, A_CASE.id()), another.sequenceNumber());

        SubjectIndexVerification verification = verify();

        assertThat(verification.missing()).isEqualTo(deviationAt(hidden.sequenceNumber()));
        assertThat(verification.unfounded()).isEqualTo(deviationAt(another.sequenceNumber()));
    }

    @Test
    void aMessageWithoutItsKey_isUnreadable() {
        activate();
        AuditRecord record = append();
        loseKeyOf(record);

        assertThat(verify().unreadable()).isEqualTo(deviationAt(record.sequenceNumber()));
        assertThat(verify().erased()).isEmpty();
    }

    @Test
    void aMessageWhoseKeyWasDestroyedOnRecord_isErased_notUnreadable() {
        activate();
        AuditRecord record = append();
        loseKeyOf(record);
        keys.recordDestruction(KEY, append().sequenceNumber());

        SubjectIndexVerification verification = verify();

        assertThat(verification.unreadable()).isEqualTo(Deviation.NONE);
        assertThat(verification.erased()).containsExactly(Map.entry(KEY, 1L));
        assertThat(verification.indexMatches()).as("its lines cannot be checked any more").isTrue();
    }

    /** A key cannot encrypt anything once it is destroyed, so its record explains only what was there before. */
    @Test
    void aMessageFromAfterTheDestruction_isNotExplainedByIt() {
        activate();
        keys.recordDestruction(KEY, append().sequenceNumber());
        AuditRecord record = append();
        loseKeyOf(record);

        assertThat(verify().unreadable()).isEqualTo(deviationAt(record.sequenceNumber()));
    }

    /** The key is there, so the stored bytes were changed; the destruction of a key explains nothing about that. */
    @Test
    void aMessageThatCannotBeReadWithItsKey_isUnreadable() {
        activate();
        AuditRecord record = append();
        reader.put(record.envelope().eventId(), RecordSubjects.unknown(UnindexedReason.UNREADABLE));
        keys.recordDestruction(KEY, append().sequenceNumber());

        assertThat(verify().unreadable()).isEqualTo(deviationAt(record.sequenceNumber()));
    }

    private void loseKeyOf(AuditRecord record) {
        keys.loseKeyOf(record, KEY);
        reader.put(record.envelope().eventId(), RecordSubjects.unknown(UnindexedReason.UNREADABLE));
    }

    private void activate() {
        IndexGeneration generation = index.start(GenerationReason.INITIAL, new IndexRequirements(RULES, 0), 0, NOW);
        index.activate(generation, NOW);
    }

    private AuditRecord append() {
        UUID eventId = UUID.randomUUID();
        reader.put(eventId, RecordSubjects.all(Set.of(A_CASE)));
        return chain.append(TestEvents.event(eventId));
    }

    private SubjectIndexVerification verify() {
        return service(RULES).verify().orElseThrow();
    }

    private VerifySubjectIndexService service(int rulesVersion) {
        return new VerifySubjectIndexService(index, new IndexRequirements(rulesVersion, 0),
                new SubjectIndexComparisonStep(trail, reader, index, new ErasedMessages(keys, keys), PAGE_SIZE));
    }

    private static Deviation deviationAt(long sequenceNumber) {
        return new Deviation(1, OptionalLong.of(sequenceNumber));
    }
}
