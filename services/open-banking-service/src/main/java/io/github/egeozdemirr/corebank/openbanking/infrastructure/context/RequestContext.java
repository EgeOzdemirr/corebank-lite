package io.github.egeozdemirr.corebank.openbanking.infrastructure.context;

/** Who is acting and which request chain we are in; copied into every event's envelope. */
public interface RequestContext {

    String correlationId();

    String actorUserId();
}
