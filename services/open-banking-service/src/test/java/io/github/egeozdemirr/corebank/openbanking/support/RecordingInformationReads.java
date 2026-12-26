package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import io.github.egeozdemirr.corebank.openbanking.application.port.InformationReadPublisher;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Keeps every published account information read with its outcome, in order, or refuses to store any. */
public final class RecordingInformationReads implements InformationReadPublisher {

    private final List<Recorded> recorded = new ArrayList<>();
    private boolean failing;

    @Override
    public void publish(InformationRead read, String outcome, Instant readAt) {
        if (failing) {
            throw new IllegalStateException("The outbox stores nothing");
        }
        recorded.add(new Recorded(read, outcome));
    }

    public List<Recorded> recorded() {
        return List.copyOf(recorded);
    }

    public void storeNothing() {
        failing = true;
    }

    /** The Spring test context keeps this fake between tests. */
    public void clear() {
        recorded.clear();
        failing = false;
    }

    public record Recorded(InformationRead read, String outcome) {
    }
}
