package io.github.egeozdemirr.corebank.aml.application;

import java.time.Instant;
import java.util.Optional;

/** The proposed closures no supervisor has decided on yet (ADR-0032). */
public interface ClosureBacklog {

    /** When the closure that has waited longest was proposed; empty if none waits. */
    Optional<Instant> oldestProposal();
}
