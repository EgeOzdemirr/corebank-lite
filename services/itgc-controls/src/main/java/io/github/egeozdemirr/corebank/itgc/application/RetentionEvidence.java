package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import io.github.egeozdemirr.corebank.itgc.domain.retention.RetentionReview;
import java.util.List;
import org.springframework.stereotype.Component;

/** What is on record about decisions and deletions, once all of it has been read. */
@Component
class RetentionEvidence {

    private static final List<EventSource> SOURCES =
            List.of(EventSource.CASES, EventSource.ALERT_TRIAGE, EventSource.DELETIONS);

    private final EventReading reading;
    private final EventLedger ledger;
    private final CaseSteps caseSteps;
    private final AlertTriages triages;
    private final Deletions deletions;

    RetentionEvidence(EventReading reading, EventLedger ledger, CaseSteps caseSteps, AlertTriages triages,
                      Deletions deletions) {
        this.reading = reading;
        this.ledger = ledger;
        this.caseSteps = caseSteps;
        this.triages = triages;
        this.deletions = deletions;
    }

    RetentionReview review() {
        SOURCES.forEach(reading::requireReadToTheEnd);
        return new RetentionReview(caseSteps.all(), triages.all(), deletions.all());
    }

    /** An event nobody could read may be the decision or the deletion that is missing. */
    List<UntestedEvents> untested() {
        return SOURCES.stream().flatMap(source -> ledger.untested(source).stream()).toList();
    }
}
