package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReader;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyReveal;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands out the key of a pack's encrypted part for a stated reason (ADR-0034), to whoever may open the case's parties,
 * because the key opens them too. Every time is announced in the same transaction.
 */
@Service
public class RevealEvidenceKeyService {

    private final Cases cases;
    private final EvidenceKeys keys;
    private final EvidenceEvents events;
    private final Clock clock;

    public RevealEvidenceKeyService(Cases cases, EvidenceKeys keys, EvidenceEvents events, Clock clock) {
        this.cases = cases;
        this.keys = keys;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public EvidenceKey reveal(CaseId id, RevealReason reason, CaseReader reader) {
        AmlCase closed = cases.find(id).orElseThrow(() -> CaseRefusedException.noCase(id));
        closed.requireOpenableBy(reader);
        if (closed.status() != CaseStatus.CLOSED) {
            throw CaseRefusedException.noEvidencePack();
        }
        EvidenceKey key = keys.keyOf(id).orElseThrow(CaseRefusedException::noEvidenceKey);
        events.keyRevealed(new KeyReveal(id, closed.account(), reason,
                new StaffAction(reader.staff(), clock.instant())));
        return key;
    }
}
