package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.application.port.TransferViewPublisher;
import java.time.Clock;
import org.springframework.stereotype.Component;

/** Decides which looks at transfers and reversals are recorded (ADR-0037). */
@Component
public class ViewRecorder {

    private final TransferViewPublisher views;
    private final Clock clock;

    public ViewRecorder(TransferViewPublisher views, Clock clock) {
        this.views = views;
        this.clock = clock;
    }

    /** Reviewers see anybody's transfers, so all they are shown is recorded; a customer sees what they made. */
    void shown(Viewer viewer, ViewedItems items) {
        if (viewer.requester().reviewer()) {
            publish(viewer, items, TransferView.Outcome.SHOWN);
        }
    }

    /** Whoever it was: they asked for something that exists and is not theirs. */
    void refused(Viewer viewer, ViewedItems items) {
        publish(viewer, items, TransferView.Outcome.REFUSED);
    }

    private void publish(Viewer viewer, ViewedItems items, TransferView.Outcome outcome) {
        views.publish(new TransferView(viewer, items, outcome, clock.instant()));
    }
}
