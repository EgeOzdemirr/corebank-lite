package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Destroys evidence keys once the personal data of their case may no longer be kept (ADR-0030, ADR-0034): the pack and
 * its digest stay as they are, its notes and parties can never be read again. Each destruction is announced in the same
 * transaction.
 */
@Service
public class DestroyEvidenceKeysService {

    private final EvidenceKeys keys;
    private final EvidenceEvents events;
    private final PartyRetention retention;
    private final Clock clock;

    public DestroyEvidenceKeysService(EvidenceKeys keys, EvidenceEvents events, PartyRetention retention,
                                      Clock clock) {
        this.keys = keys;
        this.events = events;
        this.retention = retention;
        this.clock = clock;
    }

    /** @return how many keys were destroyed */
    @Transactional
    public int destroyDue(int batchSize) {
        List<KeyDestruction> destroyed = keys.destroyDue(retention, clock.instant(), batchSize);
        destroyed.forEach(events::keyDestroyed);
        return destroyed.size();
    }
}
