package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The packs' keys, themselves stored encrypted (ADR-0034). */
public interface EvidenceKeys {

    /** A new random key; it is kept only once it is added. */
    EvidenceKey generate();

    void add(UUID packId, EvidenceKey key);

    /** @return empty once the key is destroyed */
    Optional<EvidenceKey> keyOf(UUID packId);

    /** Destroys the keys of packs made at that time or earlier, the oldest first. */
    List<KeyDestruction> destroyOfPacksMadeUntil(Instant madeUntil, Instant now, int limit);
}
