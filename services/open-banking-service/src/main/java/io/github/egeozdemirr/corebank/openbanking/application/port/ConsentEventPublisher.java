package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;

/** Publishes consent events in the same transaction as the change that caused them (ADR-0007). */
public interface ConsentEventPublisher {

    void publish(ConsentGranted event, Actor actor);

    void publish(ConsentClosed event, Actor actor);
}
