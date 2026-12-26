package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePackException;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyReveal;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import io.github.egeozdemirr.corebank.itgc.domain.pack.RevealReason;
import io.github.egeozdemirr.corebank.itgc.support.InMemoryEvidencePacks;
import io.github.egeozdemirr.corebank.itgc.support.TestPeriods;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A pack's key is never given out or destroyed without a record (ADR-0034). */
class EvidenceKeyServiceTest {

    private static final Duration EIGHT_YEARS = Duration.ofDays(2922);
    private static final String AUDITOR = "id-auditor1";

    private final InMemoryEvidencePacks packs = new InMemoryEvidencePacks();
    private final UUID packId = UUID.randomUUID();

    @Test
    void anAuditorIsGivenTheKey_andThatIsAnnounced() {
        keep(packId, TestPeriods.CREATED_AT);

        assertThat(serviceAt(TestPeriods.CREATED_AT).reveal(packId, RevealReason.AUDIT_SAMPLING, AUDITOR))
                .isEqualTo(TestPeriods.KEY);
        assertThat(packs.announced()).containsExactly(new KeyReveal(packId, AUDITOR, RevealReason.AUDIT_SAMPLING,
                TestPeriods.CREATED_AT));
    }

    @Test
    void theKeyIsDestroyedAtTheEndOfItsPeriod_andNotEarlier() {
        keep(packId, TestPeriods.CREATED_AT);
        Instant due = TestPeriods.CREATED_AT.plus(EIGHT_YEARS);

        assertThat(serviceAt(due.minusSeconds(1)).destroyDue(1)).isZero();
        assertThat(serviceAt(due).destroyDue(1)).isOne();

        assertThat(packs.announced()).containsExactly(new KeyDestruction(packId, TestPeriods.CREATED_AT, due));
        assertThatThrownBy(() -> serviceAt(due).reveal(packId, RevealReason.AUDIT_SAMPLING, AUDITOR))
                .isInstanceOfSatisfying(EvidencePackException.class, refused ->
                        assertThat(refused.errorCode()).isEqualTo("EVIDENCE_KEY_NOT_KEPT"));
        assertThat(packs.find(packId)).as("the pack stays").isPresent();
    }

    @Test
    void aPackThatWasNeverMade_hasNoKey() {
        assertThatThrownBy(() -> serviceAt(TestPeriods.CREATED_AT)
                .reveal(packId, RevealReason.AUDIT_SAMPLING, AUDITOR)).isInstanceOf(EvidencePackException.class);
        assertThat(packs.announced()).isEmpty();
    }

    private void keep(UUID id, Instant createdAt) {
        packs.add(new EvidencePack(new PackSummary(id, 1, createdAt.minusSeconds(1), TestPeriods.CREATED_BY,
                createdAt, "0".repeat(64)), new byte[] {1}));
        packs.add(id, TestPeriods.KEY);
    }

    private EvidenceKeyService serviceAt(Instant now) {
        return new EvidenceKeyService(packs, packs, packs, new KeyRetention(EIGHT_YEARS),
                Clock.fixed(now, ZoneOffset.UTC));
    }
}
