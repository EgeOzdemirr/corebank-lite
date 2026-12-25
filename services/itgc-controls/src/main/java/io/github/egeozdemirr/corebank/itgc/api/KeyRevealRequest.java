package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.pack.RevealReason;
import jakarta.validation.constraints.NotNull;

/** Why somebody needs a pack's key. */
record KeyRevealRequest(@NotNull RevealReason reasonCode) {
}
