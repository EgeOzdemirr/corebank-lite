package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;

/**
 * The single head of the audit chain, the place where appends queue up. Locking it makes concurrent appends take
 * turns, so every record links to exactly one predecessor and the chain never forks (ADR-0011).
 */
public interface AuditChainHead {

    /** Reads the head and holds a lock on it until the current transaction ends. */
    ChainHead lockForAppend();

    /** Moves the locked head to the record just appended. */
    void advanceTo(ChainHead head);
}
