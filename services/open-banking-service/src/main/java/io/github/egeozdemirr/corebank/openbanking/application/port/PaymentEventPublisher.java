package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.Actor;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.PaymentInitiated;

/** Publishes payment events in the same transaction as the change that caused them (ADR-0007). */
public interface PaymentEventPublisher {

    void publish(PaymentInitiated event, Actor actor);

    void publish(PaymentClosed event, Actor actor);
}
