package io.github.egeozdemirr.corebank.aml.domain.whitelist;

import java.util.Objects;

/**
 * How the analyst established that the party is not the listed one (ADR-0031). It may describe a person, so it is
 * stored only encrypted, enters no event or log, and {@link #toString()} hides it.
 */
public final class JustificationNote {

    /** Shorter text says no more than the reason code does. */
    public static final int MINIMUM_LENGTH = 20;
    public static final int MAXIMUM_LENGTH = 1000;

    private final String value;

    public JustificationNote(String value) {
        this.value = Objects.requireNonNull(value, "value").strip();
        if (this.value.length() < MINIMUM_LENGTH || this.value.length() > MAXIMUM_LENGTH) {
            throw new InvalidWhitelistProposalException("WHITELIST_NOTE_LENGTH", "The note must have "
                    + MINIMUM_LENGTH + " to " + MAXIMUM_LENGTH + " characters");
        }
    }

    /** The note itself, for encryption and for a recorded opening only. */
    public String value() {
        return value;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof JustificationNote note && value.equals(note.value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return "JustificationNote[hidden]";
    }
}
