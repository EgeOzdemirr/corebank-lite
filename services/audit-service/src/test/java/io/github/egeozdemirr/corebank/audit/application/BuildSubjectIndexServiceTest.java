package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.GenerationReason;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexDifference;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.domain.subject.RecordSubjects;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.audit.domain.subject.UnindexedReason;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditedEvent;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadKeys;
import io.github.egeozdemirr.corebank.audit.support.FakeSubjectReader;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.InMemorySubjectIndex;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BuildSubjectIndexServiceTest {

    private static final int PAGE_SIZE = 3;
    private static final int RULES = 1;
    private static final Subject A_CASE = new Subject(SubjectType.CASE, UUID.randomUUID());

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final InMemorySubjectIndex index = new InMemorySubjectIndex();
    private final FakeSubjectReader reader = new FakeSubjectReader();
    private final FakePayloadKeys keys = new FakePayloadKeys();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-28T10:00:00Z"), ZoneOffset.UTC);
    private final AuditChainRecorder chain =
            new AuditChainRecorder(trail, trail, new FakePayloadEncryptor(), reader, index, clock);
    private final List<SubjectIndexBuild> builds = new ArrayList<>();

    @Test
    void theFirstBuild_findsTheRecordsTheChainAlreadyHad_andTheOnesAfter() {
        long first = appendAbout(A_CASE);
        IntStream.range(0, 2 * PAGE_SIZE).forEach(other -> appendAbout(anotherCase()));
        long last = appendAbout(A_CASE);

        build(RULES, 0);
        long afterwards = appendAbout(A_CASE);

        assertThat(index.recordsAbout(A_CASE)).containsExactly(first, last, afterwards);
        assertThat(builds).singleElement().satisfies(build -> {
            assertThat(build.generation().reason()).isEqualTo(GenerationReason.INITIAL);
            assertThat(build.generation().backfillUpTo()).isEqualTo(last);
            assertThat(build.difference()).as("there was none before").isEmpty();
        });
    }

    @Test
    void theBuild_isARecordOfTheChain_byTheJob() {
        build(RULES, 0);

        AuditRecord record = trail.records().getLast();
        assertThat(record.envelope().eventType()).isEqualTo("AuditSubjectIndexBuilt");
        assertThat(record.envelope().topic()).isEqualTo("local:audit-service");
        assertThat(record.envelope().actorUserId()).isEqualTo("system:audit-subject-index");
    }

    @Test
    void anIndexAsRequired_isLeftAlone() {
        appendAbout(A_CASE);
        build(RULES, 0);
        long records = trail.readHead().sequenceNumber();

        build(RULES, 0);

        assertThat(builds).hasSize(1);
        assertThat(trail.readHead().sequenceNumber()).as("nothing to record").isEqualTo(records);
    }

    @Test
    void anotherKey_buildsTheIndexAgain_andSaysWhy() {
        long before = appendAbout(A_CASE);
        build(RULES, 0);
        index.changeKey("second key");
        long meanwhile = appendAbout(A_CASE);

        build(RULES, 0);

        assertThat(index.recordsAbout(A_CASE)).containsExactly(before, meanwhile);
        assertThat(builds.getLast().generation().reason()).isEqualTo(GenerationReason.KEY_CHANGED);
        assertThat(builds.getLast().difference()).as("hashes of two keys do not compare").isEmpty();
        assertThat(index.generationsKept()).as("the old hashes are gone").isEqualTo(1);
    }

    @Test
    void changedRules_buildTheIndexAgain_withoutADifferenceNobodyCouldRead() {
        appendAbout(A_CASE);
        build(RULES, 0);

        build(RULES + 1, 0);

        assertThat(builds.getLast().generation().reason()).isEqualTo(GenerationReason.RULES_CHANGED);
        assertThat(builds.getLast().difference()).isEmpty();
    }

    /** The rebuild repairs the index, so what was wrong with it has to stay on record (ADR-0039). */
    @Test
    void aRequestedRebuild_repairsTheIndex_andCountsWhatWasHidden() {
        long hidden = appendAbout(A_CASE);
        build(RULES, 0);
        index.hide(A_CASE, hidden);

        build(RULES, 1);
        build(RULES, 1);

        assertThat(index.recordsAbout(A_CASE)).containsExactly(hidden);
        assertThat(builds).as("one request, one rebuild").hasSize(2);
        assertThat(builds.getLast().generation().reason()).isEqualTo(GenerationReason.REBUILD_REQUESTED);
        assertThat(builds.getLast().difference()).contains(new IndexDifference(1, 0));
    }

    @Test
    void aBuildThatStops_goesOnWhereItWas() {
        IntStream.range(0, PAGE_SIZE).forEach(other -> appendAbout(anotherCase()));
        long beyondTheFirstPage = appendAbout(A_CASE);
        FailingOnce failing = new FailingOnce(beyondTheFirstPage);

        assertThatThrownBy(() -> service(RULES, 0, failing).build()).isInstanceOf(IllegalStateException.class);
        assertThat(index.newest()).map(IndexGeneration::filledUpTo).contains((long) PAGE_SIZE);
        long meanwhile = appendAbout(A_CASE);
        service(RULES, 0, failing).build();

        assertThat(index.recordsAbout(A_CASE)).containsExactly(beyondTheFirstPage, meanwhile);
        assertThat(builds).singleElement().satisfies(build -> assertThat(build.generation().number()).isEqualTo(1));
    }

    @Test
    void anUnfinishedBuildWithAnotherKey_isReplaced() {
        long record = appendAbout(A_CASE);
        assertThatThrownBy(() -> service(RULES, 0, new FailingOnce(record)).build())
                .isInstanceOf(IllegalStateException.class);
        index.changeKey("second key");

        build(RULES, 0);

        assertThat(index.recordsAbout(A_CASE)).containsExactly(record);
        assertThat(builds).singleElement()
                .satisfies(build -> assertThat(build.generation().reason()).isEqualTo(GenerationReason.KEY_CHANGED));
    }

    /** The first generation lacks the records made under the other key; they must not look hidden. */
    @Test
    void aKeyChangedByMistakeAndBack_losesNoRecord_andReportsNoDifference() {
        long before = appendAbout(A_CASE);
        build(RULES, 0);
        index.changeKey("wrong key");
        long meanwhile = appendAbout(A_CASE);
        assertThatThrownBy(() -> service(RULES, 0, new FailingOnce(before)).build())
                .isInstanceOf(IllegalStateException.class);
        index.changeKey("first key");
        assertThat(index.active()).as("incomplete, so it answers nothing").isEmpty();

        build(RULES, 0);

        assertThat(index.recordsAbout(A_CASE)).containsExactly(before, meanwhile);
        assertThat(builds.getLast().generation().reason()).isEqualTo(GenerationReason.KEY_CHANGED);
        assertThat(builds.getLast().difference()).isEmpty();
    }

    @Test
    void recordsWhoseSubjectsAreUnknown_areCounted() {
        UUID unreadable = UUID.randomUUID();
        reader.put(unreadable, RecordSubjects.unknown(UnindexedReason.UNREADABLE));
        chain.append(TestEvents.event(unreadable));

        build(RULES, 0);

        assertThat(builds.getLast().unindexedRecords()).isEqualTo(1);
    }

    /** The records are read once to fill it and once to compare it; what differs must not answer searches. */
    @Test
    void anIndexThatDoesNotSayWhatTheChainSays_isNotActivated_untilARebuildDoes() {
        long record = appendAbout(A_CASE);
        SubjectReader mistaken = new SubjectReader() {
            @Override
            public RecordSubjects subjectsOf(AuditedEvent event) {
                return reader.subjectsOf(event);
            }

            @Override
            public RecordSubjects subjectsOf(AuditRecord read) {
                return RecordSubjects.all(Set.of());
            }
        };

        assertThatThrownBy(() -> service(RULES, 0, mistaken).build())
                .isInstanceOf(SubjectIndexMismatchException.class);
        assertThatThrownBy(() -> build(RULES, 0)).as("the same generation again")
                .isInstanceOf(SubjectIndexMismatchException.class);
        assertThat(index.active()).isEmpty();
        build(RULES, 1);

        assertThat(index.recordsAbout(A_CASE)).containsExactly(record);
    }

    /** That a record is gone is for the chain's own check to say; the build must not wait for it for ever. */
    @Test
    void recordsCutFromTheEndOfTheChain_doNotStopTheBuild() {
        long kept = appendAbout(A_CASE);
        trail.remove(appendAbout(anotherCase()));

        build(RULES, 0);

        assertThat(index.recordsAbout(A_CASE)).containsExactly(kept);
    }

    private void build(int rulesVersion, int rebuildRequest) {
        service(rulesVersion, rebuildRequest, reader).build();
    }

    private BuildSubjectIndexService service(int rulesVersion, int rebuildRequest, SubjectReader subjectReader) {
        IndexGenerationRecorder generations = new IndexGenerationRecorder(trail, index,
                new IndexRequirements(rulesVersion, rebuildRequest), chain, (envelope, build) -> {
                    builds.add(build);
                    return "{}";
                }, clock);
        return new BuildSubjectIndexService(generations,
                new SubjectIndexFillStep(trail, subjectReader, index, index, PAGE_SIZE),
                new SubjectIndexComparisonStep(trail, reader, index, new ErasedMessages(keys, keys), PAGE_SIZE));
    }

    private long appendAbout(Subject subject) {
        UUID eventId = UUID.randomUUID();
        reader.put(eventId, RecordSubjects.all(Set.of(subject)));
        return chain.append(TestEvents.event(eventId)).sequenceNumber();
    }

    private static Subject anotherCase() {
        return new Subject(SubjectType.CASE, UUID.randomUUID());
    }

    /** Stops at one record the first time, as a service that is shut down would. */
    private final class FailingOnce implements SubjectReader {

        private final long sequenceNumber;
        private Optional<RuntimeException> failure = Optional.of(new IllegalStateException("stopped"));

        FailingOnce(long sequenceNumber) {
            this.sequenceNumber = sequenceNumber;
        }

        @Override
        public RecordSubjects subjectsOf(AuditedEvent event) {
            return reader.subjectsOf(event);
        }

        @Override
        public RecordSubjects subjectsOf(AuditRecord record) {
            if (record.sequenceNumber() == sequenceNumber && failure.isPresent()) {
                RuntimeException stopped = failure.get();
                failure = Optional.empty();
                throw stopped;
            }
            return reader.subjectsOf(record);
        }
    }
}
