package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.staff.ActorId;
import java.time.Instant;
import java.util.Objects;

/**
 * That somebody's note was refused because it names a party (ADR-0034). It confirms the name to its writer, so it is on
 * record like an opening; never the name.
 */
public record PartyNameRefusal(NoteSubject subject, ActorId writer, Instant at) {

    public PartyNameRefusal {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(at, "at");
    }
}
