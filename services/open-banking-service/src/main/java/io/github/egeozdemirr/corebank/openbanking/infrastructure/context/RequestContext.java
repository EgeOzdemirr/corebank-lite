package io.github.egeozdemirr.corebank.openbanking.infrastructure.context;

/**
 * Which request chain we are in; copied into every event's envelope. The actor is passed explicitly by the use case
 * (ADR-0026): a customer's id or a system actor.
 */
public interface RequestContext {

    String correlationId();
}
