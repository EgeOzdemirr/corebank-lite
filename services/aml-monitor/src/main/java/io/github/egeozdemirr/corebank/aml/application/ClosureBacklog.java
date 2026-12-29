package io.github.egeozdemirr.corebank.aml.application;

import java.time.Instant;
import java.util.List;

/** The proposed closures no supervisor has decided on yet (ADR-0032). */
public interface ClosureBacklog {

    /** When each of them was proposed, the one that has waited longest first. */
    List<Instant> proposals();
}
