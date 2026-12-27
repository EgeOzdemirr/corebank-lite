package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.AmlView;
import io.github.egeozdemirr.corebank.aml.application.RecordViewService;
import io.github.egeozdemirr.corebank.aml.application.ViewEvents;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Keeps the looks at the monitoring's data that were recorded (ADR-0038), or fails to. */
public final class RecordedViews implements ViewEvents {

    private final List<AmlView> views = new ArrayList<>();
    private boolean failing;

    /** Somebody who looks for a reason; which one does not matter to the test. */
    public static Viewer investigating(StaffId staff) {
        return new Viewer(staff, false, Optional.of(ViewReason.INVESTIGATION));
    }

    public RecordViewService recordedAt(Clock clock) {
        return new RecordViewService(this, clock);
    }

    public List<AmlView> all() {
        return List.copyOf(views);
    }

    public void clear() {
        views.clear();
    }

    public void failToRecord() {
        failing = true;
    }

    @Override
    public void viewed(AmlView view) {
        if (failing) {
            throw new IllegalStateException("no record");
        }
        views.add(view);
    }
}
