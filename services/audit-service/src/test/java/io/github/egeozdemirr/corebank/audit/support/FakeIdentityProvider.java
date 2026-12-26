package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.application.port.IdentityEvents;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** An identity provider whose list of events a test fills, clears and turns off. */
public final class FakeIdentityProvider implements IdentityEvents {

    private final List<IdentityEvent> events = new ArrayList<>();
    private boolean recording = true;

    public void has(IdentityEvent... added) {
        events.addAll(List.of(added));
    }

    public void loses(IdentityEvent lost) {
        events.remove(lost);
    }

    public void isMadeAnew() {
        events.clear();
    }

    public void records(boolean on) {
        recording = on;
    }

    @Override
    public boolean areRecorded(IdentityEventSource source) {
        return recording;
    }

    @Override
    public List<IdentityEvent> readFrom(IdentityEventSource source, Instant from, int limit) {
        return events.stream().filter(event -> !event.occurredAt().isBefore(from))
                .sorted(Comparator.comparing(IdentityEvent::occurredAt)).limit(limit).toList();
    }
}
