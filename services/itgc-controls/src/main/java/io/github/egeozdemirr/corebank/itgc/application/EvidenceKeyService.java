package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePackException;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyReveal;
import io.github.egeozdemirr.corebank.itgc.domain.pack.RevealReason;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What happens to a pack's key after the pack was made (ADR-0034): it is given to an auditor for a stated reason, and
 * destroyed at the end of its retention period. Both are announced in the same transaction.
 */
@Service
public class EvidenceKeyService {

    private final EvidencePacks packs;
    private final EvidenceKeys keys;
    private final EvidencePackEvents events;
    private final KeyRetention retention;
    private final Clock clock;

    public EvidenceKeyService(EvidencePacks packs, EvidenceKeys keys, EvidencePackEvents events,
                              KeyRetention retention, Clock clock) {
        this.packs = packs;
        this.keys = keys;
        this.events = events;
        this.retention = retention;
        this.clock = clock;
    }

    @Transactional
    public EvidenceKey reveal(UUID packId, RevealReason reason, String auditor) {
        if (packs.find(packId).isEmpty()) {
            throw EvidencePackException.noSuchPack(packId);
        }
        EvidenceKey key = keys.keyOf(packId).orElseThrow(() -> EvidencePackException.keyNotKept(packId));
        events.keyRevealed(new KeyReveal(packId, auditor, reason, clock.instant()));
        return key;
    }

    /** @return how many keys were destroyed */
    @Transactional
    public int destroyDue(int batchSize) {
        Instant now = clock.instant();
        List<KeyDestruction> destroyed = keys.destroyOfPacksMadeUntil(retention.dueUntil(now), now, batchSize);
        destroyed.forEach(events::keyDestroyed);
        return destroyed.size();
    }
}
