package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import java.time.Instant;

/** The stored alerts, append-only (ADR-0028). */
public interface AlertStore {

    /**
     * Adds the alert unless one with its id is there already, which a match raised twice gives; the first one stays.
     *
     * @return whether it was added
     */
    boolean addIfAbsent(Alert alert, EventId raisedBy, Instant recordedAt);
}
