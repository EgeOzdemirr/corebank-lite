package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.application.port.PaymentEventPublisher;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents.Published;
import java.util.ArrayList;
import java.util.List;

/** Keeps every published payment event with its actor, in order. */
public final class RecordingPaymentEvents implements PaymentEventPublisher {

    private final List<Published> published = new ArrayList<>();

    @Override
    public void publish(PaymentInitiated event, Actor actor) {
        published.add(new Published(event, actor));
    }

    @Override
    public void publish(PaymentClosed event, Actor actor) {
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
