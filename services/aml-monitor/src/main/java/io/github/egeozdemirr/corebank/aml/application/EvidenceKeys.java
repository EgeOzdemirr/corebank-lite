package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** The keys of the packs' encrypted parts, one per part, themselves stored encrypted (ADR-0034). */
public interface EvidenceKeys {

    /** New random keys for one pack; they are kept only once they are added. */
    PackKeys generate();

    void add(CaseId id, PackKeys keys);

    /** @return empty once the key is destroyed, or if the pack never had one */
    Optional<EvidenceKey> keyOf(CaseId id, EvidencePart part);

    /** Destroys the parties' keys whose case was closed as long ago as its outcome asks for, the oldest first. */
    List<KeyDestruction> destroyDueOfParties(PartyRetention retention, Instant now, int limit);

    /** Destroys the notes' keys whose case record is due for deletion, the oldest first. */
    List<KeyDestruction> destroyDueOfNotes(RecordRetention retention, Instant now, int limit);
}
