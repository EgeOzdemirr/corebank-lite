package io.github.egeozdemirr.corebank.transfer.application;

import java.time.Instant;
import java.util.Objects;

/** A look at transfers or reversals that is to be recorded (ADR-0037). */
public record TransferView(Viewer viewer, ViewedItems items, Outcome outcome, Instant viewedAt) {

    public TransferView {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(viewedAt, "viewedAt");
    }

    /** The names are part of the published event. */
    public enum Outcome {
        SHOWN,
        /** It exists and is not theirs to see; they are told that it does not exist (ADR-0012). */
        REFUSED
    }
}
