package io.github.egeozdemirr.corebank.itgc.domain.retention;

/** What the monitoring has to delete once its retention period has ended (ADR-0034). */
public enum RetainedItem {
    /** A closed case with everything about it. */
    CASE_RECORD("record of case"),
    /** An alert dismissed without a case, with everything about it. */
    DISMISSAL_RECORD("record of dismissed alert"),
    /** The key of the notes in a case's evidence pack. */
    NOTES_KEY("notes key of case"),
    /** The key of the parties in a case's evidence pack. */
    PARTIES_KEY("parties key of case");

    private final String label;

    RetainedItem(String label) {
        this.label = label;
    }

    String label() {
        return label;
    }
}
