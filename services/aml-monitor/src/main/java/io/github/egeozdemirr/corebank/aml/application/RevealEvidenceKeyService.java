package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReader;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStatus;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyReveal;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hands out the key of one encrypted part of a pack for a stated reason (ADR-0034), to whoever may open the same data
 * in the case itself. Every time is announced in the same transaction.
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
    public EvidenceKey reveal(CaseId id, EvidencePart part, RevealReason reason, CaseReader reader) {
        reader.requireOwnReason(reason);
        AmlCase closed = cases.find(id).orElseThrow(() -> CaseRefusedException.noCase(id));
        closed.requireOpenableBy(reader);
        if (closed.status() != CaseStatus.CLOSED) {
            throw CaseRefusedException.noEvidencePack();
        }
        EvidenceKey key = keys.keyOf(id, part).orElseThrow(CaseRefusedException::noEvidenceKey);
        events.keyRevealed(new KeyReveal(id, closed.account(), part, reason,
                new StaffAction(reader.staff(), clock.instant())));
        return key;
    }
}
