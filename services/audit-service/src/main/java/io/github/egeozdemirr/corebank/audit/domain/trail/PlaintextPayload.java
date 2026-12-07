package io.github.egeozdemirr.corebank.audit.domain.trail;

import java.util.Objects;

/**
 * The message of a record written before payload encryption, stored as published (format v1). Such records are
 * append-only like every other, so they cannot be encrypted afterwards (ADR-0014); new records are never plaintext.
 */
public record PlaintextPayload(String text) implements StoredPayload {

    public PlaintextPayload {
        Objects.requireNonNull(text, "text");
    }

    @Override
    public HashFormat hashFormat() {
        return HashFormat.V1;
    }

    /** Never the text: it holds personal data. */
    @Override
    public String toString() {
        return "PlaintextPayload[withheld]";
    }
}
