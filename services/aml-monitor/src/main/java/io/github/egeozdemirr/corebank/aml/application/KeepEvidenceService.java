package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the evidence of every closed case (ADR-0034). The pack is made in the transaction that closes the case: there
 * is no closed case without one, and nobody chooses which cases get one. Its notes and parties are encrypted with a key
 * of the case's own, which is stored beside it until {@link DestroyEvidenceKeysService} destroys it.
 */
@Service
public class KeepEvidenceService {

    private final GatherEvidenceService evidence;
    private final EvidencePackFormat format;
    private final EvidencePacks packs;
    private final EvidenceKeys keys;
    private final EvidenceEvents events;
    private final EvidenceFailures failures;

    public KeepEvidenceService(GatherEvidenceService evidence, EvidencePackFormat format, EvidencePacks packs,
                               EvidenceKeys keys, EvidenceEvents events, EvidenceFailures failures) {
        this.evidence = evidence;
        this.format = format;
        this.packs = packs;
        this.keys = keys;
        this.events = events;
        this.failures = failures;
    }

    /**
     * Called in the transaction that stores the closure. Whatever goes wrong undoes the closure, so it is reported: the
     * case would otherwise stay open with nobody but the supervisor knowing.
     */
    @Transactional
    public void keep(AmlCase closed) {
        boolean kept = false;
        try {
            EvidenceKey key = EvidenceKey.random();
            EvidencePack pack = format.pack(evidence.of(closed), key);
            packs.add(pack);
            keys.add(closed.id(), key);
            events.generated(pack);
            kept = true;
        } finally {
            if (!kept) {
                failures.notKept(closed.id());
            }
        }
    }

    @Transactional(readOnly = true)
    public EvidencePack packOf(CaseId id) {
        return packs.find(id).orElseThrow(CaseRefusedException::noEvidencePack);
    }
}
