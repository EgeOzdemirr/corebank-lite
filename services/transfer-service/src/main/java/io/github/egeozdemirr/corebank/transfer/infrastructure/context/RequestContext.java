package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

/**
 * Who is acting and which request chain we are in: the subject of the validated access token (ADR-0012) or a named
 * system actor (ADR-0008).
 */
public interface RequestContext {

    String correlationId();

    String actorUserId();
}
