package io.github.egeozdemirr.corebank.itgc.domain.pack;

import java.time.Instant;
import java.util.UUID;

/**
 * A pack's key was destroyed at the end of its retention period, by the job named here.
 *
 * @param packCreatedAt when the period began
 */
public record KeyDestruction(UUID packId, Instant packCreatedAt, Instant at) {

    public static final String JOB = "itgc-pack-retention";
    /** How the event names it (ADR-0008). */
    public static final String ACTOR = "system:" + JOB;
}
