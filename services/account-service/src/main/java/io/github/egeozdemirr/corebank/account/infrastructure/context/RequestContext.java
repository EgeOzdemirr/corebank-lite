package io.github.egeozdemirr.corebank.account.infrastructure.context;

/** Who is acting (the subject of the validated access token, ADR-0012) and which request chain we are in. */
public interface RequestContext {

    String correlationId();

    String actorUserId();
}
