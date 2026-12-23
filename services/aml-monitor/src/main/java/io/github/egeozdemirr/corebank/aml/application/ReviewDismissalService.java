package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;
import io.github.egeozdemirr.corebank.aml.domain.casework.ReviewVerdict;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriageRefusedException;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A supervisor reviews a sampled dismissal (ADR-0032, K10): upholds it, or sends the alert back to the queue. */
@Service
public class ReviewDismissalService {

    private final TriagedAlerts alerts;
    private final Dismissals dismissals;
    private final CaseworkEvents events;
    private final Clock clock;

    public ReviewDismissalService(TriagedAlerts alerts, Dismissals dismissals, CaseworkEvents events, Clock clock) {
        this.alerts = alerts;
        this.dismissals = dismissals;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    public Dismissal review(AlertId id, ReviewVerdict verdict, StaffId supervisor) {
        Dismissal reviewed = alerts.findForChange(id).orElseThrow(() -> TriageRefusedException.noAlert(id))
                .dismissal().orElseThrow(() -> TriageRefusedException.noDismissal(id))
                .reviewed(verdict, new StaffAction(supervisor, clock.instant()));
        dismissals.addReview(reviewed);
        events.decided(reviewed);
        return reviewed;
    }
}
