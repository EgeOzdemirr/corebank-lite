package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import java.time.Clock;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Destroys evidence keys once what they open may no longer be kept (ADR-0030, ADR-0034): the parties' with the parties
 * of the case's transfers, the notes' with the case record. The pack and its digest stay as they are; the part can
 * never be read again. Each destruction is announced in the same transaction.
 */
@Service
public class DestroyEvidenceKeysService {

    private final EvidenceKeys keys;
    private final EvidenceEvents events;
    private final PartyRetention partyRetention;
    private final RecordRetention recordRetention;
    private final Clock clock;

    public DestroyEvidenceKeysService(EvidenceKeys keys, EvidenceEvents events, PartyRetention partyRetention,
                                      RecordRetention recordRetention, Clock clock) {
        this.keys = keys;
        this.events = events;
        this.partyRetention = partyRetention;
        this.recordRetention = recordRetention;
        this.clock = clock;
    }

    /** @return how many keys were destroyed */
    @Transactional
    public int destroyDueOfParties(int batchSize) {
        return announced(keys.destroyDueOfParties(partyRetention, clock.instant(), batchSize));
    }

    /** @return how many keys were destroyed */
    @Transactional
    public int destroyDueOfNotes(int batchSize) {
        return announced(keys.destroyDueOfNotes(recordRetention, clock.instant(), batchSize));
    }

    private int announced(List<KeyDestruction> destroyed) {
        destroyed.forEach(events::keyDestroyed);
        return destroyed.size();
    }
}
