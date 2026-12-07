package io.github.egeozdemirr.corebank.audit.domain.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecordHasher;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHash;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;
import io.github.egeozdemirr.corebank.audit.domain.trail.HashFormat;
import io.github.egeozdemirr.corebank.audit.domain.trail.PlaintextPayload;
import io.github.egeozdemirr.corebank.audit.support.TestEvents;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChainVerifierTest {

    private static final Instant RECORDED_AT = Instant.parse("2026-12-04T10:00:00Z");
    private static final int CHAIN_LENGTH = 5;

    private final List<AuditRecord> chain = chainOf(CHAIN_LENGTH);

    @Test
    void soundChain_isValid() {
        ChainVerification verification = verify(chain, headOf(chain));

        assertThat(verification.isValid()).isTrue();
        assertThat(verification.verifiedRecords()).isEqualTo(CHAIN_LENGTH);
        assertThat(verification.firstBreak()).isEmpty();
        assertThat(verification).hasToString("VALID (5 records)");
    }

    /** A trail started before payload encryption goes on with encrypted records in the same chain (ADR-0014). */
    @Test
    void plaintextRecordsFollowedByEncryptedOnes_formOneValidChain() {
        List<AuditRecord> mixed = new ArrayList<>();
        ChainHead head = ChainHead.GENESIS;
        for (int index = 0; index < 2; index++) {
            EventEnvelope envelope = TestEvents.envelope(UUID.randomUUID());
            PlaintextPayload message = new PlaintextPayload("{\"record\":" + index + "}");
            long sequenceNumber = head.nextSequenceNumber();
            AuditRecord legacy = new AuditRecord(sequenceNumber, envelope, message, RECORDED_AT, head.hash(),
                    AuditRecordHasher.hash(sequenceNumber, envelope, message, RECORDED_AT, head.hash()));
            mixed.add(legacy);
            head = legacy.asHead();
        }
        AuditRecord encrypted = AuditRecord.append(head, TestEvents.envelope(UUID.randomUUID()),
                TestEvents.ciphertext("after"), RECORDED_AT);
        mixed.add(encrypted);

        assertThat(mixed).extracting(AuditRecord::hashFormat)
                .containsExactly(HashFormat.V1, HashFormat.V1, HashFormat.V2);
        assertThat(verify(mixed, encrypted.asHead()).isValid()).isTrue();
    }

    @Test
    void emptyChain_isValidAgainstTheGenesisHead() {
        assertThat(verify(List.of(), ChainHead.GENESIS).isValid()).isTrue();
    }

    @Test
    void changedPayload_breaksTheChainAtThatRecord() {
        chain.set(2, withPayload(chain.get(2), "changed"));

        assertBroken(verify(chain, headOf(chain)), 3, BreakReason.RECORD_HASH_MISMATCH, 2);
    }

    @Test
    void changedPreviousHash_breaksTheChainAtThatRecord() {
        AuditRecord record = chain.get(3);
        chain.set(3, new AuditRecord(record.sequenceNumber(), record.envelope(), record.payload(),
                record.recordedAt(), ChainHash.GENESIS, record.hash()));

        assertBroken(verify(chain, headOf(chain)), 4, BreakReason.PREVIOUS_HASH_MISMATCH, 3);
    }

    /** An intruder who also recomputes the changed record's own hash is caught by the next record's link. */
    @Test
    void rehashedRecord_breaksTheLinkOfTheNextRecord() {
        AuditRecord record = chain.get(1);
        AuditRecord changed = withPayload(record, "changed");
        chain.set(1, new AuditRecord(changed.sequenceNumber(), changed.envelope(), changed.payload(),
                changed.recordedAt(), changed.previousHash(), AuditRecordHasher.hash(changed.sequenceNumber(),
                        changed.envelope(), changed.payload(), changed.recordedAt(), changed.previousHash())));

        assertBroken(verify(chain, headOf(chain)), 3, BreakReason.PREVIOUS_HASH_MISMATCH, 2);
    }

    @Test
    void missingRecord_isASequenceGap() {
        ChainHead head = headOf(chain);
        chain.remove(1);

        assertBroken(verify(chain, head), 2, BreakReason.SEQUENCE_GAP, 1);
    }

    /** Removing the last records leaves every remaining link intact; only the stored head shows it. */
    @Test
    void removedTail_isAHeadMismatch() {
        ChainHead head = headOf(chain);
        List<AuditRecord> shortened = chain.subList(0, 3);

        assertBroken(verify(shortened, head), 4, BreakReason.HEAD_MISMATCH, 3);
    }

    @Test
    void headBehindTheRecords_isAHeadMismatch() {
        assertBroken(verify(chain, chain.get(1).asHead()), 3, BreakReason.HEAD_MISMATCH, CHAIN_LENGTH);
    }

    @Test
    void verifier_stopsAtTheFirstBreak() {
        chain.set(1, withPayload(chain.get(1), "changed"));
        chain.set(3, withPayload(chain.get(3), "changed"));
        ChainVerifier verifier = new ChainVerifier();

        assertThat(verifier.accept(chain.get(0))).isTrue();
        assertThat(verifier.accept(chain.get(1))).isFalse();
        assertThat(verifier.accept(chain.get(2))).isFalse();

        assertBroken(verifier.finish(headOf(chain)), 2, BreakReason.RECORD_HASH_MISMATCH, 1);
    }

    @Test
    void verification_needsANonNegativeCountAndABreakWhenBroken() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ChainVerification.valid(-1));
        assertThatNullPointerException()
                .isThrownBy(() -> ChainVerification.broken(1, null));
    }

    private static void assertBroken(ChainVerification verification, long sequenceNumber, BreakReason reason,
                                     long verifiedRecords) {
        assertThat(verification.isValid()).isFalse();
        assertThat(verification.firstBreak()).contains(new ChainBreak(sequenceNumber, reason));
        assertThat(verification.verifiedRecords()).isEqualTo(verifiedRecords);
        assertThat(verification).hasToString("BROKEN at " + sequenceNumber + ": " + reason);
    }

    private static ChainVerification verify(List<AuditRecord> records, ChainHead storedHead) {
        ChainVerifier verifier = new ChainVerifier();
        records.forEach(verifier::accept);
        return verifier.finish(storedHead);
    }

    private static List<AuditRecord> chainOf(int length) {
        List<AuditRecord> records = new ArrayList<>();
        ChainHead head = ChainHead.GENESIS;
        for (int index = 0; index < length; index++) {
            UUID eventId = UUID.randomUUID();
            AuditRecord record = AuditRecord.append(head, TestEvents.envelope(eventId),
                    TestEvents.ciphertext(eventId.toString()), RECORDED_AT);
            records.add(record);
            head = record.asHead();
        }
        return records;
    }

    private static ChainHead headOf(List<AuditRecord> records) {
        return records.getLast().asHead();
    }

    private static AuditRecord withPayload(AuditRecord record, String ciphertextMarker) {
        return new AuditRecord(record.sequenceNumber(), record.envelope(), TestEvents.ciphertext(ciphertextMarker),
                record.recordedAt(), record.previousHash(), record.hash());
    }
}
