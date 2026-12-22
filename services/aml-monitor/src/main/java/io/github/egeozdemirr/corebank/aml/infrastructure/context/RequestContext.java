package io.github.egeozdemirr.corebank.aml.infrastructure.context;

/** Which request chain the current work belongs to; copied into the envelope of every event it causes. */
public interface RequestContext {

    String correlationId();
}
