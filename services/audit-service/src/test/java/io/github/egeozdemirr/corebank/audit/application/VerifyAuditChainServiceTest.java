package io.github.egeozdemirr.corebank.audit.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.verification.BreakReason;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainBreak;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import io.github.egeozdemirr.corebank.audit.support.FakePayloadEncryptor;
import io.github.egeozdemirr.corebank.audit.support.InMemoryAuditTrail;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class VerifyAuditChainServiceTest {

    private static final int PAGE_SIZE = 3;

    private final InMemoryAuditTrail trail = new InMemoryAuditTrail();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), ZoneOffset.UTC);
    private final RecordAuditEventService recorder = new RecordAuditEventService(trail,
            new AuditChainRecorder(trail, trail, new FakePayloadEncryptor(), clock), clock);
    private final VerifyAuditChainService service = new VerifyAuditChainService(trail, PAGE_SIZE);

    @Test
    void emptyTrail_isValid() {
        ChainVerification verification = service.verify();

        assertThat(verification.isValid()).isTrue();
        assertThat(verification.verifiedRecords()).isZero();
    }

    @Test
    void chainLongerThanAPage_isWalkedPageByPage() {
        recordEvents(7);

        ChainVerification verification = service.verify();

        assertThat(verification.isValid()).isTrue();
        assertThat(verification.verifiedRecords()).isEqualTo(7);
        assertThat(trail.pageReads()).containsExactly(3, 3, 1);
    }

    @Test
    void chainOfWholePages_endsWithAnEmptyPage() {
        recordEvents(6);

        assertThat(service.verify().isValid()).isTrue();
        assertThat(trail.pageReads()).containsExactly(3, 3, 0);
    }

    @Test
    void breakOnALaterPage_isFoundAndTheWalkStopsThere() {
        recordEvents(9);
        trail.replace(5, record -> new AuditRecord(record.sequenceNumber(), record.envelope(), record.payload(),
                record.recordedAt(), ChainHash.GENESIS, record.hash()));

        ChainVerification verification = service.verify();

        assertThat(verification.firstBreak()).contains(new ChainBreak(5, BreakReason.PREVIOUS_HASH_MISMATCH));
        assertThat(verification.verifiedRecords()).isEqualTo(4);
        assertThat(trail.pageReads()).containsExactly(3, 3);
    }

    @Test
    void removedTail_isReportedAgainstTheStoredHead() {
        recordEvents(4);
        trail.remove(4);
        trail.remove(3);

        assertThat(service.verify().firstBreak()).contains(new ChainBreak(3, BreakReason.HEAD_MISMATCH));
    }

    private void recordEvents(int count) {
        IntStream.range(0, count).forEach(index -> recorder.record(TestEvents.event(UUID.randomUUID())));
    }
}
