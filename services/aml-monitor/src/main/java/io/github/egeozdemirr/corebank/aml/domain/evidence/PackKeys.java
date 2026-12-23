package io.github.egeozdemirr.corebank.aml.domain.evidence;

import java.util.Objects;

/** The two keys of one pack (ADR-0034). They differ, or whoever may open the notes could open the parties. */
public record PackKeys(EvidenceKey notes, EvidenceKey parties) {

    public PackKeys {
        Objects.requireNonNull(notes, "notes");
        Objects.requireNonNull(parties, "parties");
        if (notes.equals(parties)) {
            throw new IllegalArgumentException("each part of a pack has a key of its own");
        }
    }

    public static PackKeys random() {
        return new PackKeys(EvidenceKey.random(), EvidenceKey.random());
    }

    public EvidenceKey of(EvidencePart part) {
        return switch (part) {
            case NOTES -> notes;
            case PARTIES -> parties;
        };
    }
}
