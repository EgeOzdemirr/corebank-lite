package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePackException;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Makes the evidence pack of the audit period (ADR-0034) and keeps it for good. Whoever asks for one chooses nothing:
 * it always covers the whole period up to now, and every one made is on record.
 */
@Service
public class EvidencePackService {

    private final GatherPeriodEvidenceService evidence;
    private final EvidencePackFormat format;
    private final EvidencePacks packs;
    private final EvidenceKeys keys;
    private final EvidencePackEvents events;
    private final Clock clock;

    public EvidencePackService(GatherPeriodEvidenceService evidence, EvidencePackFormat format, EvidencePacks packs,
                               EvidenceKeys keys, EvidencePackEvents events, Clock clock) {
        this.evidence = evidence;
        this.format = format;
        this.packs = packs;
        this.keys = keys;
        this.events = events;
        this.clock = clock;
    }

    /**
     * REPEATABLE_READ: every query sees the same moment, or a control that runs meanwhile would be in one table of the
     * pack and missing in another.
     */
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public PackSummary make(String createdBy) {
        EvidenceKey key = keys.generate();
        EvidencePack pack = format.pack(evidence.gather(UUID.randomUUID(), createdBy, clock.instant()), key);
        packs.add(pack);
        keys.add(pack.summary().id(), key);
        events.generated(pack.summary());
        return pack.summary();
    }

    @Transactional(readOnly = true)
    public EvidencePack get(UUID id) {
        return packs.find(id).orElseThrow(() -> EvidencePackException.noSuchPack(id));
    }

    @Transactional(readOnly = true)
    public List<PackSummary> latest(int limit) {
        return packs.latest(limit);
    }
}
