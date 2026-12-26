package io.github.egeozdemirr.corebank.itgc.domain.pack;

import java.time.Instant;
import java.util.UUID;

/** Somebody was given a pack's key. */
public record KeyReveal(UUID packId, String givenTo, RevealReason reason, Instant at) {
}
