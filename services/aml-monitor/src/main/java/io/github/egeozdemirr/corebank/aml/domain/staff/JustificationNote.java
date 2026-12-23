package io.github.egeozdemirr.corebank.aml.domain.staff;

import java.util.Objects;

/**
 * Why a member of the AML staff decided something, in their own words (ADR-0031, ADR-0032). It may describe a person,
 * so it is stored only encrypted, enters no event or log, and {@link #toString()} hides it. It never contains an IBAN
 * or a TCKN: the alerts lead to the parties, whose data is erased on its own schedule (ADR-0030). Nor does it name
 * them, which {@link PartyNameCheck} makes sure of where the parties are known.
 */
public final class JustificationNote {

    /** Shorter text says no more than the reason code does. */
    public static final int MINIMUM_LENGTH = 20;
    public static final int MAXIMUM_LENGTH = 1000;

    private final String value;

    private JustificationNote(String value) {
        this.value = value;
    }

    /** A note as someone wrote it, refused if it breaks a rule. */
    public static JustificationNote of(String text) {
        String stripped = Objects.requireNonNull(text, "text").strip();
        if (stripped.length() < MINIMUM_LENGTH || stripped.length() > MAXIMUM_LENGTH) {
            throw InvalidNoteException.length(MINIMUM_LENGTH, MAXIMUM_LENGTH);
        }
        if (PersonalNumbers.appearIn(stripped)) {
            throw InvalidNoteException.personalNumber();
        }
        return new JustificationNote(stripped);
    }

    /** A note read back: it was accepted under the rules of its time and must stay readable. */
    public static JustificationNote stored(String text) {
        return new JustificationNote(Objects.requireNonNull(text, "text"));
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
