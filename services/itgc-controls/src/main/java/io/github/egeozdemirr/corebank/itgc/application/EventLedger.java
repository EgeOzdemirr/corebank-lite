package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import java.util.List;

/** How far each topic was read, and every event of it that nobody could read. */
public interface EventLedger {

    /** The offset after the last one read in this partition; zero if none was. */
    long nextOffset(EventPosition position);

    void moveBehind(EventPosition position);

    /** Adds them, unless they are on record. */
    void addUntested(UntestedEvents events);

    List<UntestedEvents> untested(EventSource source);
}
