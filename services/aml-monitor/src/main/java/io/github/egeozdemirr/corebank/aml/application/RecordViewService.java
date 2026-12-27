package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Records what somebody is about to be shown, in the transaction that read it: no record, no answer (ADR-0038). */
@Service
public class RecordViewService {

    private final ViewEvents events;
    private final Clock clock;

    public RecordViewService(ViewEvents events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void shown(Viewer viewer, ViewReason reason, ViewedItems items) {
        events.viewed(new AmlView(items, reason, new StaffAction(viewer.staff(), clock.instant())));
    }
}
