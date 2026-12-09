package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.application.port.ConsentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import java.util.ArrayList;
import java.util.List;

/** Keeps every published event with its actor, in order. */
public final class RecordingConsentEvents implements ConsentEventPublisher {

    /** One published event and who caused it. */
    public record Published(Object event, Actor actor) {
    }

    private final List<Published> published = new ArrayList<>();

    @Override
    public void publish(ConsentGranted event, Actor actor) {
        published.add(new Published(event, actor));
    }

    @Override
    public void publish(ConsentClosed event, Actor actor) {
        published.add(new Published(event, actor));
    }

    /** Forgets every event; the Spring test context keeps this fake between tests. */
    public void clear() {
        published.clear();
    }

    public List<Published> published() {
        return List.copyOf(published);
    }
}
