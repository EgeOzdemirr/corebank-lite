package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The keys of the packs' encrypted parts, one per pack, themselves stored encrypted (ADR-0034). */
public interface EvidenceKeys {

    void add(CaseId id, EvidenceKey key);

    /** @return empty once the key is destroyed, or if the pack never had one */
    Optional<EvidenceKey> keyOf(CaseId id);

    /** Destroys the keys whose case was closed as long ago as its outcome asks for, the oldest closure first. */
    List<KeyDestruction> destroyDue(PartyRetention retention, Instant now, int limit);
}
